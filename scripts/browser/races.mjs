import assert from 'node:assert/strict'
import {randomUUID} from 'node:crypto'
import {setTimeout as sleep} from 'node:timers/promises'
import {chromium} from 'playwright-core'
import {account,docker} from '../bank.mjs'
import {compose} from '../test-project.mjs'

const sql=query=>docker(['exec','-T','mysql','sh','-c',
  'MYSQL_PWD=$(cat /run/db/password) mysql -N -B -umatharena matharena_test'],query+';').trim()
const browser=await chromium.launch({channel:process.env.MA_BROWSER||'msedge',headless:true})
const rule={exam:'MATH_1',syllabusYear:2027,pointId:'11',count:5}
const safe=data=>assert.doesNotMatch(JSON.stringify(data),/"(correct|feedback|myValue|expected|steps|explanation|verdict|answer)":/)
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
      // 故障回归会同步等待 Docker。让浏览器按协议心跳，并在连接替换后停止旧定时器。
      const heartbeat=setInterval(()=>{
        if(window.ws!==ws||ws.readyState!==WebSocket.OPEN){clearInterval(heartbeat);return}
        window.send('PING')
      },10000)
      ws.addEventListener('close',()=>clearInterval(heartbeat),{once:true})
    },ticket).then(()=>until(()=>page.evaluate(()=>window.frames[0]?.type || (window.ws.readyState===3?'CLOSED':''))))
  }
  async function send(type,id){
    await page.evaluate(([type,id])=>{window.frames=[];window.send(type,id)},[type,id])
  }
  const frames=()=>page.evaluate(()=>window.frames)
  return {call,uid,page,socket,send,frames}
}
const path=id=>'/attempts/'+id
const ticket=(s,r=rule)=>s.call('/tickets','POST',r)
const active=s=>s.call('/active')
const stop=(s,t)=>s.call('/tickets/'+t.ticketId,'DELETE')
async function connect(s){assert.equal(await s.socket(),'AUTH_OK')}
async function invite(a,b,seconds){
  const r=await a.call('/invitations','POST',rule)
  if(seconds)sql('UPDATE duel_room SET duration_sec='+seconds+' WHERE id='+r.attemptId)
  await b.call('/invitations/join','POST',{code:r.code})
  return r.attemptId
}
async function start(a,b,id){
  await Promise.all([a.send('READY',id),b.send('READY',id)])
  await until(async()=> (await a.call(path(id))).state==='RUNNING')
}
const end=(s,id)=>s.call(path(id)+'/finish','POST')
const result=(s,id)=>s.call(path(id)+'/result')
const grade=(s,id,n,value,key,status=200)=>s.call(path(id)+'/items/'+n+'/answers','POST',{value},status,key)
const values=['','B','8','C','3','A','1/2','5/2','D','2/3','-1/2']
try{
 const [a,b,c]=await Promise.all([student(),student(),student()])
 await connect(a)
 await a.send('PING')
 await until(async()=> (await a.frames()).some(f=>f.type==='PONG'))
 assert.ok(['ERROR','CLOSED'].includes(await a.socket(true)))
 await Promise.all([connect(a),connect(b),connect(c)])
 console.log('PASS WS one-use authentication, heartbeat and connection replacement')
 const practice=await a.call('/practices','POST',{filter:{exam:rule.exam,syllabusYear:2027},source:'FREE',count:1,questionIds:['1']})
 const oldKey=randomUUID()
 await grade(a,practice.attemptId,1,'B',oldKey)
 const id=await invite(a,b)
 const pre=await a.call(path(id))
 assert.ok(!pre.items)
 await c.call(path(id),'GET',undefined,404)
 await c.send('SUBSCRIBE',id)
 await until(async()=> (await c.frames()).some(f=>f.type==='ERROR'))
 await start(a,b,id)
 const [sa,sb]=await Promise.all([a.call(path(id)),b.call(path(id))])
 safe(sa);safe(sb)
 assert.deepEqual(sa.items,sb.items)
 assert.equal(sa.items.length,5)
 await a.call(path(practice.attemptId),'GET',undefined,409)
 await grade(a,practice.attemptId,1,'B',oldKey,409)
 const key=randomUUID(),correct=values[sa.items[0].question.versionId]
 const replies=await Promise.all(Array.from({length:8},()=>grade(a,id,1,correct,key)))
 safe(replies)
 assert.equal(new Set(replies.map(r=>r.submissionId)).size,1)
 await grade(a,id,1,'changed',key,409)
 await grade(a,id,1,correct,randomUUID(),409)
 await until(async()=> (await b.frames()).some(f=>f.payload.opponent?.answered===1))
 safe(await b.frames())
 await connect(b)
 await b.send('SUBSCRIBE',id)
 const snap=await until(async()=> (await b.frames()).find(f=>f.type==='SNAPSHOT'))
 assert.equal(snap.payload.opponent.answered,1)
 assert.deepEqual(snap.payload.me.acceptedSlots,[])
 assert.equal(snap.payload.deadlineAt,sa.deadlineAt)
 await Promise.all([end(a,id),end(b,id)])
 const ar=await result(a,id),br=await result(b,id)
 assert.equal(ar.me.result,'WIN')
 assert.equal(br.me.result,'LOSS')
 assert.equal(ar.me.correct,1)
 safe(br.reviews)
 assert.equal(ar.me.elapsedMs,600000)
 assert.equal(sql('SELECT COUNT(*) FROM outbox_event WHERE attempt_id='+id),'1')
 assert.deepEqual(await grade(a,id,1,correct,key),replies[0])
 await a.send('READY',id)
 await until(async()=> (await a.frames()).some(f=>f.type==='ERROR'))
 await grade(a,id,2,'1',randomUUID(),410)
 console.log('PASS same paper, no leaks, ownership, reconnect, concurrent replay x8, simultaneous finish, old frames, one event')
 // 校验回执中的修订与时间。重放原键必须返回首次响应，新键只读取当前状态。
 const manual=await invite(a,b)
 await start(a,b,manual)
 const finishPath=path(manual)+'/finish'
 const revision=(await a.call(path(manual))).revision
 await c.call(finishPath,'POST',undefined,404)
 const finishKey=randomUUID()
 const first=await a.call(finishPath,'POST',undefined,200,finishKey)
 assert.equal(first.state,'RUNNING')
 assert.equal(first.revision,revision+1)
 assert.deepEqual(await end(a,manual),first)
 const last=await end(b,manual)
 assert.equal(last.state,'FINISHED')
 assert.equal(last.revision,revision+2)
 assert.deepEqual(await a.call(finishPath,'POST',undefined,200,finishKey),first)
 assert.deepEqual(await end(a,manual),{...last,finishedAt:first.finishedAt})
 assert.deepEqual(await end(b,manual),last)
 assert.equal(sql('SELECT COUNT(*) FROM outbox_event WHERE attempt_id='+manual),'1')
 console.log('PASS finish ownership, first and last revision, same-key replay, fresh-key replay and single event')
 const timed=await invite(a,b,3)
 await start(a,b,timed)
 const row=(await a.call(path(timed))).items[0]
 const once=randomUUID(),v=values[row.question.versionId]
 const receipt=await grade(a,timed,1,v,once)
 await until(async()=> (await b.frames()).some(f=>f.type==='FINISHED'&&f.attemptId===timed))
 assert.equal((await result(a,timed)).me.result,'WIN')
 assert.deepEqual(receipt,await grade(a,timed,1,v,once))
 await grade(a,timed,2,'1',randomUUID(),410)
 assert.equal(sql('SELECT COUNT(*) FROM duel_answer WHERE room_id='+timed),'1')
 console.log('PASS timed close without polling and replay after cutoff')
 // 发起请求时仍在作答期，故意持有房间行锁跨越截止。事务获得锁后必须重新读时钟。
 const boundary=await invite(a,b,8)
 await start(a,b,boundary)
 const locked=await a.call(path(boundary))
 const lateValue=values[locked.items[0].question.versionId]
 const {spawn}=await import('node:child_process')
 const guard=spawn('docker',[...compose,
   'exec','-T','mysql','sh','-c','MYSQL_PWD=$(cat /run/db/password) mysql -N -B --unbuffered -umatharena matharena_test'])
 guard.stdin.end('START TRANSACTION; SELECT id FROM duel_room WHERE id='+boundary+' FOR UPDATE; SELECT SLEEP(8.1); COMMIT;')
 await new Promise((resolve,reject)=>{
   guard.stdout.once('data',resolve)
   guard.once('exit',()=>reject(Error('lock not acquired')))
 })
 assert.ok(Date.now()<Date.parse(locked.deadlineAt))
 const pending=grade(a,boundary,1,lateValue,randomUUID(),410)
 await pending
 assert.equal(sql('SELECT COUNT(*) FROM duel_answer WHERE room_id='+boundary),'0')
 console.log('PASS request blocked across DB deadline was rejected')
 // 交卷先等待房间锁，锁释放时已越过数据库截止。此时双方均以截止时刻完成。
 const cutoff=await invite(a,b)
 await start(a,b,cutoff)
 const beforeFinish=await a.call(path(cutoff))
 const hold=spawn('docker',[...compose,
   'exec','-T','mysql','sh','-c','MYSQL_PWD=$(cat /run/db/password) mysql -N -B --unbuffered -umatharena matharena_test'])
 const released=new Promise((resolve,reject)=>{
   hold.once('error',reject)
   hold.once('close',resolve)
 })
 hold.stdin.end('START TRANSACTION; UPDATE duel_room SET due_at=UTC_TIMESTAMP(3)+INTERVAL 1 SECOND WHERE id='+cutoff+
   '; SELECT id FROM duel_room WHERE id='+cutoff+'; SELECT SLEEP(1.5); COMMIT;')
 await Promise.race([new Promise(resolve=>hold.stdout.once('data',resolve)),released.then(()=>{throw Error('cutoff lock lost')})])
 const lateFinish=await end(a,cutoff)
 assert.equal(await released,0)
 assert.equal(lateFinish.state,'FINISHED')
 assert.equal(lateFinish.revision,beforeFinish.revision+1)
 assert.equal(Date.parse(lateFinish.finishedAt),Number(sql('SELECT UNIX_TIMESTAMP(due_at)*1000 FROM duel_room WHERE id='+cutoff)))
 assert.deepEqual(await end(b,cutoff),lateFinish)
 assert.equal(sql('SELECT COUNT(*) FROM outbox_event WHERE attempt_id='+cutoff),'1')
 console.log('PASS finish across locked deadline, both members at DB cutoff, one revision and one event')
 const abandoned=await invite(a,b)
 sql('UPDATE duel_room SET due_at=UTC_TIMESTAMP(3) WHERE id='+abandoned)
 await until(async()=> (await active(a)).state==='IDLE')
 assert.equal((await a.call(path(abandoned))).state,'CANCELLED')
 const same=await Promise.all(Array.from({length:6},()=>ticket(a)))
 assert.equal(new Set(same.map(t=>t.ticketId)).size,1)
 const tb=await ticket(b,{...rule,exam:'MATH_2'})
 const tc=await ticket(c,{...rule,pointId:undefined})
 await sleep(1100)
 for(const s of [a,b,c])assert.ok((await active(s)).ticketId)
 await stop(b,tb);await stop(c,tc)
 await a.call('/tickets','POST',{...rule,exam:'MATH_2'},409)
 sql('UPDATE match_ticket SET expires_at=UTC_TIMESTAMP(3) WHERE id='+same[0].ticketId)
 await until(async()=> (await active(a)).state==='IDLE')
 assert.equal((await a.call('/tickets/'+same[0].ticketId)).state,'EXPIRED')
 console.log('PASS READY timeout, duplicate queue x6, exam and topic isolation, ticket expiry')
 // 分差 110，甲先等 11 秒，乙仍在初始窗口，双方都达到 120 后才可配对。
 sql('UPDATE duel_rating SET elo=1310 WHERE user_id='+a.uid+" AND exam='MATH_1'")
 const ta=await ticket(a),peer=await ticket(b)
 sql('UPDATE match_ticket SET queued_at=UTC_TIMESTAMP(3)-INTERVAL 11 SECOND WHERE id='+ta.ticketId)
 await sleep(1100)
 assert.equal((await active(a)).ticketId,ta.ticketId)
 // 仅测试库，借用刚取消的好友房唯一键模拟建房事务冲突。解除后验证原票恢复。
 const pair=ta.ticketId+'-'+peer.ticketId
 sql("UPDATE duel_room SET pair_key='"+pair+"' WHERE id="+abandoned+
   '; UPDATE match_ticket SET queued_at=UTC_TIMESTAMP(3)-INTERVAL 11 SECOND WHERE id='+peer.ticketId)
 await until(async()=> (await a.call('/tickets/'+ta.ticketId)).revision>=3)
 assert.equal((await active(a)).ticketId,ta.ticketId)
 sql('UPDATE duel_room SET pair_key=NULL WHERE id='+abandoned)
 const ranked=await until(async()=> (await active(a)).attemptId)
 assert.equal((await active(b)).attemptId,ranked)
 await a.call('/tickets/'+ta.ticketId,'DELETE',undefined,409)
 assert.equal(sql("SELECT COUNT(*) FROM duel_room WHERE pair_key='"+pair+"'"),'1')
 console.log('PASS dual ELO widening, actual creation rollback, original ticket recovery, committed cancellation rejected')
 await start(a,b,ranked)
 const paper=(await a.call(path(ranked))).items
 for(const item of paper) await grade(a,ranked,item.slot,values[item.question.versionId])
 await end(b,ranked)
 const final=await result(a,ranked)
 assert.equal(final.me.correct,5)
 assert.ok(final.me.elapsedMs<600000)
 await until(async()=> (await result(a,ranked)).projectionState==='DONE',30000)
 const again=await ticket(a)
 await stop(a,again)
 console.log('PASS auto-finish, ranked 5/5 and next match after settlement')
 const cancelRule={...rule,exam:'MATH_3',count:2}
 for(let i=0;i<4;i++){
   const a1=await ticket(a,cancelRule)
   const [b1,cancel]=await Promise.all([ticket(b,cancelRule),a.call('/tickets/'+a1.ticketId,'DELETE',undefined,[200,409])])
   if(cancel.status===200){
     assert.equal(cancel.data.state,'CANCELLED')
     assert.equal((await active(a)).state,'IDLE')
     await stop(b,b1)
   }else{
     assert.equal(cancel.code,'MATCH_COMMITTED')
     const live=(await active(a)).attemptId
     assert.equal((await active(b)).attemptId,live)
     sql('UPDATE duel_room SET due_at=UTC_TIMESTAMP(3) WHERE id='+live)
     await until(async()=> (await active(a)).state==='IDLE')
   }
 }
 const logout=await student()
 await connect(logout)
 await logout.call('/auth/logout','POST')
 await until(()=>logout.page.evaluate(()=>window.ws.readyState===3))
 console.log('PASS cancellation races x4, logout closes connection')
 await Promise.all([a,b].map(async s=>{
   await s.send('PING')
   await until(async()=> (await s.frames()).some(f=>f.type==='PONG'))
 }))
 console.log('PASS both WebSockets responsive before Redis offline scenario')
 // 在隔离环境验证 Redis 故障和进程重启。待恢复的票据不会与本场好友赛共用席位。
 const recover=await invite(a,b)
 await start(a,b,recover)
 const initial=await a.call(path(recover))
 const waiting=await ticket(c,{...rule,count:3})
 sql("UPDATE match_ticket SET state='RESERVING',lease_id=UUID(),lease_until=UTC_TIMESTAMP(3)+INTERVAL 2 SECOND WHERE id="+waiting.ticketId)
 try{
   docker(['stop','redis'])
   const replay=randomUUID()
   const value=values[initial.items[0].question.versionId]
   const saved=await grade(a,recover,1,value,replay)
   assert.deepEqual(await grade(a,recover,1,value,replay),saved)
   await c.call('/tickets','POST',rule,503)
   await until(async()=> (await c.call('/tickets/'+waiting.ticketId)).state==='QUEUED')
 }finally{docker(['start','redis'])}
 docker(['restart','app'])
 await until(async()=>{
   try{return (await fetch('http://127.0.0.1:18089/health/ready')).ok}catch{return false}
 },60000)
 await Promise.all([connect(a),connect(b)])
 const restored=await a.call(path(recover))
 assert.equal(restored.deadlineAt,initial.deadlineAt)
 assert.deepEqual(restored.me.acceptedSlots,[1])
 assert.equal((await c.call('/tickets/'+waiting.ticketId)).queuedAt,waiting.queuedAt)
 await stop(c,waiting)
 await Promise.all([end(a,recover),end(b,recover)])
 console.log('PASS Redis offline answer and replay, lease recovery, process restart and original deadline')
}finally{await browser.close()}
