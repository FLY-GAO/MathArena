import assert from 'node:assert/strict'
import {randomUUID} from 'node:crypto'
import {setTimeout as sleep} from 'node:timers/promises'
import {mkdir} from 'node:fs/promises'
import {chromium} from 'playwright-core'
import {account,docker} from '../bank.mjs'

const sql=query=>docker(['exec','-T','mysql','sh','-c',
  'MYSQL_PWD=$(cat /run/db/password) mysql -N -B -umatharena matharena_test'],query+';').trim()
const user=await account(),other=await account()
const {call}=user,uid=(await call('/me')).id
const filter={exam:'MATH_1',syllabusYear:2027}
const create=async (ids,source='FREE')=>(await call('/practices','POST',{filter,count:ids.length,source,questionIds:ids})).attemptId
const day=ago=>new Date(Date.now()+28800000-ago*86400000).toISOString().slice(0,10)
const report=()=>call('/me/report?exam=MATH_1&from='+day(30)+'&to='+day(0))
const reviews=async()=> (await call('/me/reviews')).items
const suggest=()=>call('/me/recommendations','POST',filter)
async function waitDone(){
  for(let i=0;i<80;i++){if((await report()).pending===0)return;await sleep(250)}
  throw Error('projection timeout')
}
const cold=await suggest()
assert.ok(cold.length===5&&cold.every(s=>s.evidence.attempts===0&&s.question.current.difficulty<=2))
const id=await create(['1','2','3','4','5'])
const answer=(id,n,value,key)=>call('/attempts/'+id+'/items/'+n+'/answers','POST',{value},200,key)
const key=randomUUID()
await Promise.all(Array.from({length:5},()=>answer(id,1,'A',key)))
await sleep(150)
for(const [i,v] of ['8','B','5','A'].entries())await answer(id,i+2,v)
await waitDone()
const data=await report()
assert.equal(data.points[0].attempts,5)
assert.equal(data.points[0].correct,2)
assert.equal(data.points[0].weak,true)
assert.equal(data.days.reduce((x,d)=>x+d.answered,0),5)
const expected=sql('SELECT ROUND(TIMESTAMPDIFF(MICROSECOND,a.starts_at,MAX(s.accepted_at))/5000) FROM attempt a JOIN submission s ON s.attempt_id=a.id WHERE a.id='+id+' GROUP BY a.starts_at')
assert.equal(data.points[0].averageMs,Number(expected))
assert.deepEqual((await reviews()).map(x=>x.questionId),['1','3','4'])
assert.equal((await reviews())[0].wrongCount,1)
assert.equal((await other.call('/me/reviews')).items.length,0)
await other.call('/me/reviews/1','PUT',{mastered:true},404)
const weak=await suggest()
assert.equal(weak[0].reason,'薄弱知识点')
assert.equal(weak[0].evidence.attempts,5)
assert.equal(weak[0].evidence.correct,2)
await other.call('/practices','POST',{filter,source:'RECOMMENDED',recommendationId:weak[0].id,count:1,questionIds:[weak[0].question.questionId]},404)
console.log('PASS cold start, exact 2/5, duration reconciled to submissions, weak point, wrong book and cross-user denial')
// 将测试用户首题事件前移一天，验证跨日到期和重练。重放掌握操作触发按历史时间重算。
sql('UPDATE learning_fact SET occurred_at=occurred_at-INTERVAL 1 DAY,study_day=study_day-INTERVAL 1 DAY WHERE user_id='+uid+' AND question_id=1')
await call('/me/reviews/1','PUT',{mastered:false})
assert.equal((await suggest())[0].reason,'到期错题')
const again=await create(['1'],'REVIEW')
await answer(again,1,'B')
await waitDone()
assert.equal((await reviews())[0].stage,1)
assert.equal((await reviews())[0].dueDay,day(-3))
await call('/me/checkins','POST')
for(const period of ['ALL','WEEK','MONTH'])assert.equal((await call('/rankings?type=CHECKIN&period='+period)).self.score,1)
console.log('PASS due priority, first review +3 days, three check-in boards')
const browser=await chromium.launch({channel:process.env.MA_BROWSER||'msedge',headless:true})
const errors=[]
async function login(user){
  const p=await browser.newPage({viewport:{width:1280,height:850}})
  p.setDefaultTimeout(9000)
  p.on('pageerror',e=>errors.push(e.message))
  await p.goto('http://127.0.0.1:18089/login')
  await p.getByLabel('账号',{exact:true}).fill(user.login)
  await p.getByLabel('密码',{exact:true}).fill(user.password)
  await p.getByRole('button',{name:'登录',exact:true}).click()
  return p
}
try{
  await mkdir('test-results',{recursive:true})
  const p=await login(user)
  const open=()=>p.getByRole('link',{name:'学习中心'}).click()
  const btn=name=>p.getByRole('button',{name,exact:true}).first()
  const shot=async(name,width)=>{
    await p.setViewportSize({width,height:860})
    await p.waitForTimeout(400)
    assert.ok(await p.evaluate(()=>document.documentElement.scrollWidth<=innerWidth),name)
    await p.screenshot({path:'test-results/'+name+'.png',fullPage:true})
  }
  await open()
  await p.locator('canvas').first().waitFor()
  await shot('learning',1280)
  await shot('learning-mobile',360)
  await btn('错题本').click()
  await btn('标记掌握').click()
  await btn('撤回掌握').waitFor()
  await btn('撤回掌握').click()
  await btn('撤回掌握').waitFor({state:'detached'})
  await shot('wrongbook',390)
  await btn('重练').click()
  await p.locator('.choice').first().click()
  await btn('提交答案').click()
  await p.getByText('回答错误',{exact:true}).waitFor()
  await waitDone()
  const first=(await reviews())[0]
  assert.equal(first.wrongCount,2)
  assert.equal(first.stage,0)
  await open()
  await btn('推荐练习').click()
  await btn('开始练习').click()
  await p.locator('.stem').waitFor()
  assert.equal(sql('SELECT COUNT(*) FROM attempt WHERE user_id='+uid+' AND recommendation_id IS NOT NULL'),'1')
  await open()
  await btn('排行榜').click()
  await p.getByLabel('排行类型').selectOption('CHECKIN')
  await p.getByText(/我的排名/).first().waitFor()
  await shot('ranking',768)
  const admin=await login(await account(true))
  await admin.getByRole('link',{name:'结算异常'}).click()
  await admin.getByRole('heading',{name:'结算异常'}).waitFor()
  assert.deepEqual(errors,[])
  console.log('PASS Edge charts, mastery toggle, retry relapse, recommended practice, board and admin route')
}finally{await browser.close()}
