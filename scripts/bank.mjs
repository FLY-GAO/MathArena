import assert from 'node:assert/strict'
import { randomUUID } from 'node:crypto'
import { execFileSync } from 'node:child_process'
import katex from '../web/node_modules/katex/dist/katex.mjs'

const origin='http://127.0.0.1:18089'
import {compose,testProject} from './test-project.mjs'
export const docker=(args,input)=>execFileSync('docker',[...compose,...args],{encoding:'utf8',input,timeout:90000})
const config=JSON.parse(docker(['config','--format','json']))
assert.equal(config.name,testProject)
assert.equal(config.services.app.environment.MA_DATABASE,'matharena_test')
assert.equal(config.services.app.environment.MA_COOKIE_NAME,'ma_test_refresh')
assert.equal(String(config.services.web.ports[0].published),'18089')

export async function account(admin=false) {
  const login='p'+randomUUID().replaceAll('-','').slice(0,20), password=randomUUID()
  let token='', cookie=''
  async function call(path,method='GET',body,status=200,key=randomUUID(),retry=true) {
    const headers={Origin:origin,'Content-Type':'application/json','Idempotency-Key':key}
    if (token&&!path.startsWith('/auth/')) headers.Authorization='Bearer '+token
    if(cookie)headers.Cookie=cookie
    const res=await fetch(origin+'/api/v1'+path,{method,headers,body:JSON.stringify(body),signal:AbortSignal.timeout(20000)})
    const result=await res.json()
    if(result.code==='ACCESS_EXPIRED'&&retry){
      await call('/auth/refresh','POST')
      return call(path,method,body,status,key,false)
    }
    if(Array.isArray(status)){
      assert.ok(status.includes(res.status),path+' '+res.status+' '+result.message)
      return {status:res.status,code:result.code,data:result.data}
    }
    assert.equal(res.status,status,path+' '+res.status+' '+result.message)
    if(result.data?.accessToken){
      token=result.data.accessToken
      cookie=res.headers.get('set-cookie').split(';')[0]
    }
    return result.data
  }
  if(admin)docker(['exec','-T','app','java','-jar','app.jar','--server.port=0','--ma.bootstrap-admin=true'],login+'\n'+password+'\n')
  else await call('/auth/register','POST',{login,password,nickname:'微积分同学'})
  await call('/auth/login','POST',{login,password})
  return {call,login,password}
}

function safe(o) {
  assert.doesNotMatch(JSON.stringify(o), /"(expected|steps|solution|explanation|answer|verdict|feedback|correct|isCorrect|myValue)":/)
}
const val=x=>x.split('/').map(Number).reduce((a,b)=>a/b)
const integral=(fn,n=10000)=>Array.from({length:n},(_,i)=>fn((i+.5)/n)/n).reduce((a,b)=>a+b)
const x=.00001, h=.001
const f=t=>t*t*Math.exp(2*t)
const implied=t=>(Math.sqrt(28-3*t*t)-t)/2
const det=([a,b,c,d,e,f,g,h,i])=>a*(e*i-f*h)-b*(d*i-f*g)+c*(d*h-e*g)
// 独立计算，极限用小量数值交叉检验，积分用中点求积。另核对解析推导。
const checks=[
 Math.sin(3*x)/x, (1-Math.cos(4*x))/x**2,Math.log1p(2*x)/Math.expm1(3*x),
 (Math.sqrt(1+6*x)-1)/x,(Math.expm1(x)-x)/x**2,(Math.tan(x)-Math.sin(x))/x**3,
 1e4*(Math.sqrt(1e8+5)-1e4),(Math.log1p(x)-Math.sin(x))/x**2,
 integral(t=>t*Math.sin(2*t*x)/x),(Math.exp(Math.log1p(x)/x)-Math.E)/(Math.E*x),
 (f(h)+f(-h))/h**2,(implied(1+x)-implied(1-x))/(2*x),
 integral(t=>6*t*(1+t*t)**2),integral(t=>t*Math.log1p(t)),
 4*8-(-2)*6,det([1,2,0,0,3,1,2,0,1]),2/(3*2-1),
 det([1,2,3,2,4,6,0,1,1])===0 && 1*1-0*2!==0?2:NaN,6-4,
 Array.from({length:20},(_,i)=>i).find(a=>det([1,0,2,0,1,3,2,1,a])===0),
 (8-Math.sqrt(64-4*15))/2,det([2,0,0,0,5,0,0,0,17]),
 (1/6)/.5,3/(3+1),Array.from({length:16},(_,i)=>i.toString(2).split('1').length-1).filter(i=>i===2).length/16,
 .25*(0-1)**2+.5*(1-1)**2+.25*(2-1)**2,2*(2*2-1)-(2-3),integral(t=>t>=.25&&t<.75?1:0),6*18/36,
 [1,3,5].reduce((a,b)=>a+(b-3)**2,0)/2
]

async function verify(){
 const {call:admin}=await account(true)
 const {call:s}=await account()
 const {call:other}=await account()
 const versions=[]
 let cursor=''
 do {
   const page=await admin('/admin/versions?limit=100'+(cursor?'&cursor='+cursor:''))
   versions.push(...page.items)
   cursor=page.nextCursor
 } while(cursor)
 let rendered=0
 for(let i=1;i<=31;i++) {
   const q=versions.find(v=>v.versionId===String(i)).content
   for(const str of [q.stem,...q.options.map(o=>o.text),...q.steps,q.explanation,q.expected]){
     const chunks=str.split('$')
     assert.equal(chunks.length%2,1)
     chunks.forEach((m,j)=>{if(j%2){katex.renderToString(m,{throwOnError:true,trust:false,strict:'error'});rendered++}})
   }
   if(i<=30) {
     const options=q.options.map(o=>val(o.text.replaceAll('$','')))
     const within=v=>Math.abs(v-checks[i-1])<.0001
     if(q.kind==='SINGLE'){
       assert.equal(options.filter(within).length,1)
       assert.ok(within(options['ABCD'.indexOf(q.expected)]),'question '+i)
     }else assert.ok(within(val(q.expected)),'question '+i)
   }else{
     assert.equal(q.kind,'SUBJECTIVE')
     assert.ok(q.steps[1].includes('x/(1+x)>0'))
     for(const z of [.01,1,30])assert.ok(z>Math.log1p(z))
   }
   console.log('PASS MA'+String(i).padStart(3,'0'),q.kind)
 }
 console.log('PASS KaTeX fragments',rendered)
 const filter={exam:'MATH_1',syllabusYear:2027}
 const all=await s('/questions?exam=MATH_1&year=2027&limit=100')
 safe(all)
 assert.equal(all.items.filter(q=>Number(q.questionId)<=31).length,31)
 assert.equal((await s('/questions?exam=MATH_2&subject=PROBABILITY_STATS')).items.length,0)
 assert.equal((await s('/questions?exam=MATH_3&pointId=11&chapterId=10&difficulty=1&subject=CALCULUS')).items[0].questionId,'1')
 await s('/admin/versions','GET',undefined,403)
 await s('/me/favorites/1','PUT')
 safe(await s('/questions/1'))
 assert.equal((await s('/questions?exam=MATH_1&favorite=true')).items.length,1)
 assert.equal((await other('/questions/1')).favorite,false)
 await s('/me/favorites/1','DELETE')
 const create=(ids)=>s('/practices','POST',{source:'FREE',filter,count:ids.length,questionIds:ids})
 const attempt=await create(Array.from({length:31},(_,i)=>i+1))
 const path='/attempts/'+attempt.attemptId
 const view=await s(path)
 safe(view)
 await other(path,'GET',undefined,404)
 await s(path+'/result','GET',undefined,409)
 for(const row of view.items) {
   const q=versions.find(v=>v.versionId===row.question.versionId).content
   const submit=(value,status=200,key)=>s(path+'/items/'+row.slot+'/answers','POST',{value},status,key)
   if(row.slot===2) await submit('1/0',422)
   const key=randomUUID()
   const result=await submit(q.expected,200,key)
   assert.equal(result.feedback.verdict,q.kind==='SUBJECTIVE'?'SELF_REVIEW':'CORRECT')
   assert.deepEqual(result.feedback.steps,q.steps)
   if(row.slot===1){
     assert.deepEqual(result,await submit(q.expected,200,key))
     await submit('A',409,key)
     await submit('A',409)
   }
 }
 assert.equal((await s(path+'/result')).me.correct,30)
 const second='/attempts/'+(await create([1,2])).attemptId
 const key=randomUUID()
 const receipts=await Promise.all(Array.from({length:6},()=>s(second+'/items/1/answers','POST',{value:'A'},200,key)))
 assert.equal(new Set(receipts.map(r=>r.submissionId)).size,1)
 assert.equal(receipts[0].feedback.verdict,'WRONG')
 await s(second+'/finish','POST')
 safe((await s(second+'/result')).reviews[1])
 assert.equal((await s('/me/history')).items[0].answered,1)
 console.log('PASS all submission rules, privacy, history, concurrent retry and early finish')
 const point=await admin('/admin/points','POST',{title:'复核知识点',subject:'CALCULUS',parentId:'10',code:randomUUID().replaceAll('-',''),enabled:true})
 const draft={...versions.find(v=>v.versionId==='2').content,stableCode:randomUUID(),primaryPointId:point.id,pointIds:[point.id]}
 const batch=await admin('/admin/imports','POST',{schemaVersion:'1',rows:[draft]})
 assert.equal(batch.state,'VALID')
 await admin('/admin/imports/'+batch.id+'/commit','POST')
 const current=async()=> (await admin('/admin/versions?limit=100')).items.find(v=>v.content.stableCode===draft.stableCode)
 const publish=v=>admin('/admin/versions/'+v.versionId+'/publish','POST',{revision:v.revision,reason:'已复算'})
 const initial=await current()
 await s('/questions/'+initial.questionId,'GET',undefined,404)
 const v1=await publish(initial)
 await s('/questions/'+v1.questionId)
 await admin('/admin/points/'+point.id,'PUT',{title:'复核知识点',enabled:false})
 await s('/questions/'+v1.questionId,'GET',undefined,404)
 await admin('/admin/points/'+point.id,'PUT',{title:'复核知识点',enabled:true})
 await s('/questions/'+v1.questionId)
 const old='/attempts/'+(await create([Number(v1.questionId)])).attemptId
 const v2=await publish(await admin('/admin/versions','POST',{...draft,stem:'新版 '+draft.stem}))
 assert.equal((await s('/questions/'+v2.questionId)).current.versionId,v2.versionId)
 assert.equal((await s(old)).items[0].question.versionId,v1.versionId)
 await s(old+'/finish','POST')
 await admin('/admin/questions/'+v2.questionId+'/retire','POST',{revision:v2.revision,reason:'测试完成'})
 await s('/questions/'+v2.questionId,'GET',undefined,404)
 await admin('/admin/points/'+point.id,'PUT',{title:'复核知识点',enabled:false})
 const stats=await admin('/admin/cache-stats')
 assert.ok(stats.localHits>0)
 console.log('PASS moderation, version isolation and retirement',stats)
}
if(process.argv[1].endsWith('bank.mjs'))await verify()
