// 预建 160 份独立试卷。40 个 VU 各自按绝对时刻发起四次交卷，记录实际调度偏差。
import http from 'k6/http'
import {sleep,fail} from 'k6'
import crypto from 'k6/crypto'
import encoding from 'k6/encoding'
const base='http://web/api/v1'
const key=()=>encoding.b64encode(crypto.randomBytes(18),'rawurl')
const rate=Number(__ENV.C22_RATE)
const headers={'Content-Type':'application/json',Origin:'http://127.0.0.1:18090'}
export const options={scenarios:{suite:{executor:'per-vu-iterations',vus:40,iterations:1,maxDuration:'1m'}},
  batchPerHost:12,setupTimeout:'2m',thresholds:{http_req_failed:['rate==0'],iterations:['count==40']}}
function data(response){
  if(response.status===200){
    const body=response.json()
    if(body.code==='OK')return body.data
  }
  fail('HTTP '+response.status)
}
export function setup(){
  const users=Array.from({length:160},(_,i)=>({login:'p'+Date.now()+'u'+i,password:key()}))
  function batch(path,body){
    return http.batch(users.map(u=>['POST',base+path,JSON.stringify(body(u)),{headers:{
      ...headers,'Idempotency-Key':key(),...(u.token?{Authorization:'Bearer '+u.token}:{})}}]))
  }
  batch('/auth/register',u=>({...u,nickname:u.login})).forEach(data)
  batch('/auth/login',u=>u).forEach((r,i)=>users[i].token=data(r).accessToken)
  batch('/me/checkins',()=>undefined).forEach(data)
  const papers=batch('/practices',()=>({source:'RANDOM',filter:{exam:'MATH_1',syllabusYear:2027},count:5}))
  const tasks=papers.map((r,i)=>{
    const d=data(r)
    if(!d.attemptId||d.state!=='RUNNING')fail('paper')
    return {id:d.attemptId,token:users[i].token}
  })
  // 各组在计时前以 4 并发读取冻结试题，避免 256 个客户端同时遇到冷题重建。
  for(let i=0;i<tasks.length;i+=4){
    const page=tasks.slice(i,i+4)
    http.batch(page.map(u=>['GET',base+'/attempts/'+u.id,null,{headers:{...headers,Authorization:'Bearer '+u.token}}]))
      .forEach((r,j)=>{
        const d=data(r)
        if(d.attemptId!==page[j].id||d.state!=='RUNNING'||d.items.length!==5)fail('warm')
      })
  }
  if(__ENV.C23_MIXED){
    const gate=http.get('http://arena-clock:8181/armed',{timeout:'60s'})
    const start=Number(gate.body)
    if(gate.status!==200||!Number.isInteger(start)||start<=Date.now())fail('mixed start')
    return {tasks,start}
  }
  return {tasks,start:Date.now()+1000}
}
export default function({tasks,start}){
  for(let i=__VU-1;i<tasks.length;i+=40){
    const {id,token}=tasks[i]
    const target=start+1000*i/rate
    const wait=target-Date.now()
    if(wait>0)sleep(wait/1000)
    const params={headers:{...headers,Authorization:'Bearer '+token,'Idempotency-Key':key()},timeout:'12s'}
    const began=Date.now()
    const r=http.post(base+'/attempts/'+id+'/finish','{}',params)
    const t=Date.now()
    const d=data(r)
    const ok=d.state==='FINISHED'&&!!d.finishedAt
    console.log(JSON.stringify({op:'close',n:40,i,rate,target,began,t,ms:r.timings.duration,status:r.status,ok,id}))
    if(!ok)fail('finish')
  }
}
