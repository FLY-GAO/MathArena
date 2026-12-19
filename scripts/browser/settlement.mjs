import assert from 'node:assert/strict'
import {randomUUID} from 'node:crypto'
import {setTimeout as sleep} from 'node:timers/promises'
import {chromium} from 'playwright-core'
import {account,docker} from '../bank.mjs'

const sql=query=>docker(['exec','-T','mysql','sh','-c',
  'MYSQL_PWD=$(cat /run/db/password) mysql -N -B -umatharena matharena_test'],query+';').trim()
const browser=await chromium.launch({channel:process.env.MA_BROWSER||'msedge',headless:true})
const rule={exam:'MATH_1',syllabusYear:2027,pointId:'11',count:5}
async function until(fn,ms=10000){
  const deadline=Date.now()+ms
  while(Date.now()<deadline){ const value=await fn(); if(value)return value; await sleep(100) }
  throw Error('timeout: '+fn.toString().slice(0,140))
}
async function student(){
  const {call}=await account()
  const page=await browser.newPage()
  await page.goto('http://127.0.0.1:18089/login')
  const uid=(await call('/me')).id
  async function socket(replay=false){
    const ticket=replay?'':(await call('/ws-tickets','POST')).ticket
    return page.evaluate(async pass=>{
      const ws=new WebSocket('ws://127.0.0.1:18089/ws','ma.v1')
      window.last=pass||window.last
      window.frames=[]
      window.ws=ws
      ws.onmessage=e=>window.frames.push(JSON.parse(e.data))
      await new Promise((ok,no)=>{ws.onopen=ok;ws.onerror=no})
      window.send=(type,attemptId,payload={})=>ws.send(JSON.stringify({v:1,type,requestId:crypto.randomUUID(),attemptId,payload}))
      window.send('AUTH',undefined,{ticket:window.last})
      // MQ 故障与重放可能超过网关的 35 秒读空闲时间。在浏览器侧保持心跳，避免 Node 同步等待 Docker 时漏发。
      const heartbeat=setInterval(()=>{
        if(window.ws!==ws||ws.readyState!==WebSocket.OPEN){clearInterval(heartbeat);return}
        window.send('PING')
      },10000)
      ws.addEventListener('close',()=>clearInterval(heartbeat),{once:true})
    },ticket).then(()=>until(()=>page.evaluate(()=>window.frames[0]?.type || (window.ws.readyState===3?'CLOSED':''))))
  }
  async function send(type,id){
    await page.evaluate(([type,id])=>{
      if(window.ws.readyState!==WebSocket.OPEN)throw Error('WebSocket closed before '+type)
      window.frames=[];window.send(type,id)
    },[type,id])
  }
  const frames=()=>page.evaluate(()=>window.frames)
  return {call,uid,page,socket,send,frames}
}
const path=id=>'/attempts/'+id
const ticket=(s,r=rule)=>s.call('/tickets','POST',r)
const active=s=>s.call('/active')
async function connect(s){assert.equal(await s.socket(),'AUTH_OK')}
async function start(a,b,id){
  await Promise.all([a.send('READY',id),b.send('READY',id)])
  await until(async()=> (await a.call(path(id))).state==='RUNNING')
}
const end=(s,id)=>s.call(path(id)+'/finish','POST')
const result=(s,id)=>s.call(path(id)+'/result')
const grade=(s,id,n,value,key,status=200)=>s.call(path(id)+'/items/'+n+'/answers','POST',{value},status,key)
const values=['','B','8','C','3','A','1/2','5/2','D','2/3','-1/2']

const startBroker=async()=>{
  docker(['start','rabbit'])
  await until(async()=>{try{return (await (await fetch('http://127.0.0.1:18089/health/ready')).json()).rabbit==='UP'}catch{return false}},90000)
}
const queueCount=()=>Number(docker(['exec','-T','rabbit','rabbitmqctl','list_queues','-q','-p','/matharena-test','name','messages']).match(/ma\.dead\s+(\d+)/)[1])
function duplicate(id){
  assert.match(id,/^[a-f0-9-]{36}$/)
  const result=docker(['exec','-T','rabbit','sh','-c',
    'rabbitmqadmin -u matharena -p "$(cat /run/mq/password)" -V /matharena-test publish message -e ma.events -k attempt.closed.v1 -p "$1" -m "$2"',
    'republish',JSON.stringify({message_id:id,delivery_mode:2}),JSON.stringify({eventId:id,schemaVersion:1})])
  assert.doesNotMatch(result,/not routed|unroutable/i)
}
// Only the isolated test vhost. Restore the binding even when an assertion fails.
function binding(action){
  docker(['exec','-T','rabbit','sh','-c',
   'rabbitmqadmin -u matharena -p "$(cat /run/mq/password)" -V /matharena-test bindings "$1" --source ma.events --destination-type queue --destination ma.settlement --routing-key attempt.closed.v1',
   'binding',action])
}
async function ranked(a,b){
  await Promise.all([ticket(a),ticket(b)])
  const id=await until(async()=> (await active(a)).attemptId)
  await start(a,b,id)
  return id
}
const state=id=>sql("SELECT state FROM outbox_event WHERE attempt_id="+id)
const count=(table,cond)=>Number(sql('SELECT COUNT(*) FROM '+table+' WHERE '+cond))
const board=(s,period='ALL')=>s.call('/rankings?type=ELO&exam=MATH_1&period='+period+'&limit=100')
async function win(a,b,id){
  const q=(await a.call(path(id))).items[0].question
  const k=randomUUID()
  const all=await Promise.all(Array.from({length:6},()=>grade(a,id,1,values[q.versionId],k)))
  assert.equal(new Set(all.map(x=>x.submissionId)).size,1)
  await Promise.all([end(a,id),end(b,id)])
}
try{
 const a=await student(),b=await student()
 await Promise.all([connect(a),connect(b)])
 const id=await ranked(a,b)
 try{
   docker(['stop','rabbit'])
   await win(a,b,id)
   await sleep(1400)
   assert.equal((await result(a,id)).me.correct,1)
   assert.equal(count('duel_answer','room_id='+id),1)
   assert.equal(count('rating_ledger','room_id='+id),0)
   assert.notEqual(state(id),'DONE')
   await a.call('/tickets','POST',rule,409)
   console.log('PASS broker offline, answer and result durable, no premature ratings')
 }finally{await startBroker()}
 await until(async()=> (await result(a,id)).projectionState==='DONE',60000)
 const event=sql("SELECT event_id FROM outbox_event WHERE attempt_id="+id)
 const before=queueCount()
 for(let i=0;i<3;i++)duplicate(event)
 await sleep(1500)
 assert.equal(queueCount(),before)
 assert.equal(count('consumed_event',"event_id='"+event+"'"),1)
 assert.equal(count('rating_ledger','room_id='+id),2)
 assert.equal(count('learning_fact','attempt_id='+id),10)
 assert.equal((await result(a,id)).me.delta,16)
 assert.equal((await result(b,id)).me.delta,-16)
 assert.equal((await board(a)).self.score,1216)
 assert.equal((await board(b)).self.score,1184)
 assert.equal((await board(a,'WEEK')).self.score,16)
 assert.equal((await board(a,'MONTH')).self.score,16)
 console.log('PASS restored MQ, 3 actual duplicate publishes, 1 consumption, 2 ledger rows, exactly +16/-16')
 const rev=sql('SELECT revision FROM board_revision')
 const key='ma:test:v1:rank:ELO:MATH_1:ALL:1000-01-01:'+rev
 const redis=cmd=>docker(['exec','-T','redis','sh','-c','REDISCLI_AUTH=$(cat /run/cache/password) redis-cli --raw "$1" "$2"','rank',cmd,key]).trim()
 const baseline=await board(a)
 assert.equal(redis('EXISTS'),'1')
 assert.equal(redis('DEL'),'1')
 const rebuilt=await board(a)
 assert.equal(rebuilt.degraded,false)
 assert.deepEqual(rebuilt.items,baseline.items)
 assert.equal(redis('EXISTS'),'1')
 try{
   docker(['stop','redis'])
   const sqlBoard=await board(a)
   assert.ok(sqlBoard.degraded)
   assert.deepEqual(sqlBoard.items,baseline.items)
 }finally{docker(['start','redis'])}
 console.log('PASS Redis key evicted, identical reconstruction, SQL fallback')
 const admin=await account(true)
 await connect(a);await connect(b)
 const second=await ranked(a,b)
 // 在队列不可用时破坏后锁玩家的测试数据，使第二笔积分写入失败，检查第一笔和学习投影一并回滚。
 const later=Math.max(Number(a.uid),Number(b.uid))
 try{
   docker(['stop','rabbit'])
   await win(a,b,second)
   sql("UPDATE duel_rating SET pending_attempt_id=NULL WHERE user_id="+later+" AND exam='MATH_1'")
 }finally{await startBroker()}
 await until(async()=>state(second)==='DEAD',90000)
 const failed=sql('SELECT event_id FROM outbox_event WHERE attempt_id='+second)
 assert.equal(count('consumed_event',"event_id='"+failed+"'"),0)
 assert.equal(count('rating_ledger','room_id='+second),0)
 assert.equal(count('learning_fact','attempt_id='+second),0)
 assert.equal((await board(a)).self.score,1216)
 assert.ok(queueCount()>before)
 await a.call('/admin/failures','GET',undefined,403)
 const list=await admin.call('/admin/failures?limit=100')
 assert.equal(list.items.find(x=>x.eventId===failed).failures,4)
 sql("UPDATE duel_rating SET pending_attempt_id="+second+" WHERE user_id="+later+" AND exam='MATH_1'")
 const replay='/admin/failures/'+failed+'/replay'
 await admin.call(replay,'POST',{reason:'修复隔离环境的测试指针'})
 await until(async()=>state(second)==='DONE',30000)
 await admin.call(replay,'POST',{reason:'禁止重复'},409)
 assert.equal(count('replay_audit',"event_id='"+failed+"'"),1)
 assert.equal(count('rating_ledger','room_id='+second),2)
 assert.equal(count('learning_fact','attempt_id='+second),10)
 assert.equal((await board(a)).self.score,1231)
 console.log('PASS second-player fault, transaction rollback, 4 failures, real DLQ, authorized replay, +15 exactly once')
 const originalDay=sql("SELECT study_day FROM rating_ledger WHERE room_id="+id+" LIMIT 1")
 const moveDay=day=>sql('UPDATE rating_ledger SET study_day='+day+' WHERE room_id='+id+'; UPDATE board_revision SET revision=revision+1')
 try{
   moveDay("DATE_SUB('"+originalDay+"', INTERVAL 2 MONTH)")
   assert.equal((await board(a,'WEEK')).self.score,15)
   assert.equal((await board(a,'MONTH')).self.score,15)
   assert.equal((await board(a)).self.score,1231)
 }finally{moveDay("'"+originalDay+"'")}
 assert.equal((await board(a,'MONTH')).self.score,31)
 console.log('PASS period boundary: prior month excluded, total preserved')
 await Promise.all([a,b].map(async s=>{
   await s.send('PING')
   await until(async()=> (await s.frames()).some(f=>f.type==='PONG'))
 }))
 console.log('PASS both WebSockets responsive before third match')
 const third=await ranked(a,b)
 try{
   binding('delete')
   await win(a,b,third)
   await until(async()=>sql("SELECT cause_code FROM outbox_event WHERE attempt_id="+third)==='UNROUTABLE')
   assert.equal(count('rating_ledger','room_id='+third),0)
 }finally{binding('declare')}
 await until(async()=>state(third)==='DONE',30000)
 assert.equal(count('rating_ledger','room_id='+third),2)
 assert.ok(Number(sql("SELECT sends FROM outbox_event WHERE attempt_id="+third))>=2)
 console.log('PASS mandatory return, binding restored, automatic outbox recovery')
}finally{await browser.close()}
