import assert from 'node:assert/strict'
import {randomUUID} from 'node:crypto'
import {monitorEventLoopDelay} from 'node:perf_hooks'
import {setTimeout as sleep} from 'node:timers/promises'
const origin='http://127.0.0.1:18090'
const rule={exam:'MATH_1',syllabusYear:2027,pointId:'11',count:5}
const values=['','B','8','C','3','A','1/2','5/2','D','2/3','-1/2']
const emit=x=>console.log(JSON.stringify(x))
const now=()=>performance.timeOrigin+performance.now()
const all=(users,fn)=>Promise.all(users.map(fn))
const online=new Set()
const round=process.env.C_ROUND
// 只在当前压测内部网络握手。k6 完成预热后通知对战端，等到第一题前统一起跑。
let releasePractice
if(process.env.C23_MIXED){
  const {createServer}=await import('node:http')
  await new Promise((resolve,reject)=>{
    const timeout=setTimeout(()=>reject(Error('k6 setup timeout')),90000)
    const server=createServer((request,response)=>{
      if(request.url!=='/armed'||releasePractice){response.writeHead(400).end();return}
      clearTimeout(timeout)
      releasePractice=async()=>{
        const start=Date.now()+500
        response.setHeader('Connection','close')
        response.end(String(start))
        server.close()
        emit({op:'mixed',t:Date.now(),start})
        await sleep(Math.max(0,start-Date.now()))
      }
      resolve()
    })
    server.on('error',reject)
    server.listen(8181,'0.0.0.0')
  })
}
const trace=(u,step)=>round?{step:round+'-'+step+'-'+u.i}:{}
let stopping=false
function record(op,u,began,ok=true,t=now()){
  emit({op,n:u.n,i:u.i,t,began,ms:t-began,ok,...(round&&['answer','replay','finish','auto','finishReplay'].includes(op)?{step:u.step,role:u.role}:{} )})
}
async function measure(op,u,fn){
  const t=now()
  try {const result=await fn(); record(op,u,t);return result}
  catch(e){record(op,u,t,false);throw e}
}
function safe(data){
  if(/"(correct|feedback|myValue|expected|steps|explanation|verdict|answer|value)":/.test(JSON.stringify(data)))
    throw Error('unsafe fields')
}
async function api(u,path,body,key=randomUUID()){
  const r=await fetch('http://web/api/v1'+path,{
    method:body?'POST':'GET',headers:{Origin:origin,'Content-Type':'application/json','Idempotency-Key':key,
      ...(round&&u.step?{'X-Perf-Step':u.step}:{}),
      ...(u.token?{Authorization:'Bearer '+u.token}:{})},body:JSON.stringify(body),signal:AbortSignal.timeout(15000)
  })
  const b=await r.json()
  if(r.status!==200||b.code!=='OK')throw Error(path+' '+r.status+' '+b.code)
  return b.data
}
async function seed(u){
  const creds={login:'p'+randomUUID().replaceAll('-','').slice(0,24),password:randomUUID()}
  await api(u,'/auth/register',{...creds,nickname:creds.login})
  u.token=(await api(u,'/auth/login',creds)).accessToken
}
async function wait(u,description,test,timeout=15000){
  const limit=now()+timeout
  while(now()<limit){
    const match=u.frames.find(f=>test(f))
    if(match)return match
    if(u.error)throw Error(u.error)
    await sleep(5)
  }
  throw Error('timeout '+description)
}
function send(u,type,payload={}){
  const requestId=randomUUID()
  u.ws.send(JSON.stringify({v:1,type,requestId,payload,attemptId:u.id}))
  return requestId
}
async function connect(u){
  const {ticket}=await api(u,'/ws-tickets',{})
  await measure('wsAuth',u,async()=>{
    u.frames=[]
    const ws=u.ws=new WebSocket('ws://web/ws',{protocols:['ma.v1'],headers:{Origin:origin}})
    ws.onopen=()=>send(u,'AUTH',{ticket})
    ws.onerror=()=>{u.error='socket error'}
    ws.onclose=()=>{online.delete(u);if(!stopping&&!u.replacing){u.error='disconnected';emit({op:'disconnect',n:u.n,ok:false,t:now()})}}
    ws.onmessage=e=>{
      const f=JSON.parse(e.data)
      safe(f)
      if(f.payload.opponent)assert.deepEqual(Object.keys(f.payload.opponent).sort(),['answered','finished','nickname','ready'])
      if(f.type==='ERROR')u.error=f.payload.code
      u.frames.push({...f,t:now()})
    }
    await wait(u,'AUTH',f=>f.type==='AUTH_OK')
    online.add(u)
  })
}
async function ping(){
  await all([...online].filter(u=>!u.replacing),async u=>{
    if(u.pong)return u.pong
    u.pong=measure('heartbeat',u,async()=>{
      const id=send(u,'PING')
      await wait(u,'PONG',f=>f.requestId===id&&f.type==='PONG')
    })
    try{await u.pong}finally{u.pong=null}
  })
}
async function wave(n){
  const users=Array.from({length:n},(_,i)=>({i,n}))
  for(let i=0;i<n;i+=12)await all(users.slice(i,i+12),seed)
  await all(users,connect)
  await ping()
  emit({op:'online',t:now(),n,live:online.size})
  await all(users,u=>measure('match',u,async()=>{
    const t=await measure('ticket',u,()=>api(u,'/tickets',rule))
    const f=await wait(u,'MATCHED',f=>f.ticketId===t.ticketId&&f.payload.state==='MATCHED',25000)
    u.id=f.attemptId
    assert.ok(u.id)
  }))
  await all(users,u=>measure('ready',u,async()=>{
    send(u,'READY')
    await wait(u,'RUNNING',f=>f.attemptId===u.id&&f.payload.state==='RUNNING')
  }))
  if(process.env.EXTENDED){
    await all(users.slice(0,8),u=>measure('reconnect',u,async()=>{
      u.replacing=true
      // 先确认旧连接发过的 PING，再主动关闭并重建收件箱。超时仍按失败记录。
      if(u.pong)await u.pong
      await new Promise(resolve=>{u.ws.addEventListener('close',resolve,{once:true});u.ws.close()})
      u.replacing=false
      await connect(u)
      const id=send(u,'SUBSCRIBE')
      await wait(u,'resume',f=>f.requestId===id&&f.attemptId===u.id&&f.payload.state==='RUNNING')
    }))
  }
  await all(users,async u=>{
    const data=await api(u,'/attempts/'+u.id)
    safe(data)
    u.versions=data.items.map(i=>i.question.versionId)
    assert.equal(new Set(u.versions).size,5)
  })
  for(const u of users){
    u.peer=users.find(v=>v.id===u.id&&v!==u)
    assert.deepEqual(u.versions,u.peer.versions)
  }
  // 每轮等对手实际收到进度再答下一题，避免把合并快照算成多条通知。
  if(releasePractice)await releasePractice()
  for(let slot=1;slot<=4;slot++){
    await all(users,async u=>{
      const path='/attempts/'+u.id+'/items/'+slot+'/answers'
      const key=randomUUID(),body={value:values[u.versions[slot-1]]}
      assert.ok(body.value)
      if(round)u.step=trace(u,'answer'+slot).step
      const start=now()
      const d=await measure('answer',u,async()=>{
        const r=await api(u,path,body,key)
        safe(r);assert.ok(r.submissionId);assert.equal(r.slot,slot)
        return r
      })
      if(slot===1)await measure('replay',u,async()=>{
        if(round)u.step=trace(u,'replay').step
        const replay=await api(u,path,body,key)
        safe(replay);assert.equal(replay.submissionId,d.submissionId)
      })
      const f=await wait(u.peer,'progress',f=>f.attemptId===u.id&&f.payload.opponent?.answered===slot)
        .catch(e=>{record('progress',u,start,false);throw e})
      record('progress',u,start,true,f.t)
    })
  }
  if(process.env.C_PATHS){
    // 两场留到截止。另两场一人手动交卷，对方由最后一次答题触发关场。
    const early=[...new Set(users.map(u=>u.id))].slice(0,2)
    await all(users.filter(u=>early.includes(u.id)&&u.i<u.peer.i),async u=>{
      u.step=trace(u,'finish').step
      const key=randomUUID(),path='/attempts/'+u.id+'/finish'
      const rec=await measure('finish',u,()=>api(u,path,{},key))
      assert.equal(rec.state,'RUNNING')
      const v=u.peer
      v.step=trace(v,'answer5').step
      const final=await measure('auto',v,()=>api(v,path.replace('/finish','/items/5/answers'),{value:values[v.versions[4]]}))
      assert.ok(final.submissionId)
      u.step=round+'-replay-'+(1000+u.i)
      const again=await measure('finishReplay',u,()=>api(u,path,{},key))
      assert.deepEqual(again,rec)
    })
    await all(users,async u=>{
      const f=await wait(u,'FINISHED',x=>x.payload.state==='FINISHED',16000)
      emit({op:'branch',n,i:u.i,kind:early.includes(u.id)?'auto':'timeout',t:f.t,ok:true})
    })
    emit({op:'wave',n,t:now(),live:online.size,rooms:4})
    return
  }
  // 对照同样的两批，每批 128 人。区别仅在双方是否进入同一批。
  const plan=process.env.FINISH_PLAN
  const rooms=plan?[...new Set(users.map(u=>u.id))]:[]
  await all(users,async u=>{
    if(plan){
      const late=plan==='coffset'?u.i>u.peer.i:rooms.indexOf(u.id)%2===1
      u.batch=late?2:1
      if(late)await sleep(1200)
    }
    if(round){u.step=trace(u,'finish').step;u.sent=now()}
    await measure('finish',u,async()=>{
    const r=await api(u,'/attempts/'+u.id+'/finish',{})
    assert.ok(r.finishedAt)
    if(round)u.role=r.state==='FINISHED'?'last':'first'
    })
  })
  await all(users,u=>wait(u,'FINISHED',f=>f.payload.state==='FINISHED'))
  if(round)for(const u of users){
    const f=u.frames.find(f=>f.payload.state==='FINISHED')
    emit({op:'terminal',step:u.step,role:u.role,batch:u.batch,n,i:u.i,t:f.t,began:u.sent,ms:f.t-u.sent,ok:true})
  }
  emit({op:'wave',n,t:now(),live:online.size,rooms:new Set(users.map(u=>u.id)).size})
}
let periodic
const timer=setInterval(()=>{
  if(!periodic)periodic=ping().finally(()=>{periodic=null})
},9000)
const lag=round?monitorEventLoopDelay({resolution:10}):null
lag?.enable()
let stamp=now(),cpu=process.cpuUsage()
const sample=round?setInterval(()=>{
  const t=now(),d=process.cpuUsage(cpu)
  emit({op:'driver',t,cpu:(d.user+d.system)/(t-stamp)/10,rss:process.memoryUsage().rss,
    loopP99:lag.percentile(99)/1e6,loopMax:lag.max/1e6})
  lag.reset();stamp=t;cpu=process.cpuUsage()
},1000):null
for(const n of (process.env.SMOKE?[round?8:4]:process.env.EXTENDED?[256]:[8,32,96]))await wave(n)
if(!process.env.SMOKE)await sleep(process.env.DEEP?3000:process.env.EXTENDED?60000:11000)
clearInterval(timer)
if(periodic)await periodic
clearInterval(sample)
lag?.disable()
await ping()
emit({op:'end',live:online.size,t:now()})
stopping=true
for(const u of online)u.ws.close()
