import http from 'k6/http'
import {sleep,fail} from 'k6'
import crypto from 'k6/crypto'
import encoding from 'k6/encoding'

// 每个 VU 独占账号。固定请求数，记录实际起止时间，离线检查阶段是否重叠。
const sizes=__ENV.SMOKE ? [2] : __ENV.DEEP ? [40] : [4,16,40]
const base='http://web/api/v1'
const headers={'Content-Type':'application/json',Origin:'http://127.0.0.1:18090'}
const uuid=()=>encoding.b64encode(crypto.randomBytes(18),'rawurl')
const cases=[
  ['login','/auth/login',4],
  ['hot','/questions/1',100],
  ['rank','/rankings?type=CHECKIN&period=ALL',100],
  ['paper','/practices',4]
]
export const options={
  scenarios:{suite:{executor:'per-vu-iterations',vus:Math.max(...sizes),iterations:1,maxDuration:'3m'}},
  batchPerHost:12,setupTimeout:'1m',noCookiesReset:false
}
function data(r){
  try {const b=r.json();if(r.status===200&&b.code==='OK') return b.data} catch{}
  return null
}
export function setup(){
  const users=Array.from({length:Math.max(...sizes)},(_,i)=>({
    login:'load'+Date.now()+'u'+i,password:uuid()
  }))
  function batch(path,body){
    return http.batch(users.map(u=>['POST',base+path,JSON.stringify(body(u)),{
      headers:{...headers,...(u.token?{Authorization:'Bearer '+u.token}:{})}
    }])).map(r=>data(r)||fail('setup '+path+' '+r.status))
  }
  batch('/auth/register',u=>({...u,nickname:u.login}))
  batch('/auth/login',u=>u).forEach((d,i)=>users[i].token=d.accessToken)
  batch('/me/checkins',()=>undefined)
  const params={headers:{...headers,Authorization:'Bearer '+users[0].token}}
  for(const [name,path] of cases.slice(1,3)){
    for(let i=0;i<10;i++){
      const r=http.get(base+path,params)
      if(!data(r))fail('warm '+name)
      if(!i)console.log(JSON.stringify({op:'first_'+name,n:1,t:Date.now(),ms:r.timings.duration,ok:true}))
    }
  }
  return {users,start:Date.now()+250}
}
export default function({users,start}){
  const {login,password,token}=users[__VU-1]
  function call(op,n,path,body){
    const h={...headers,'Idempotency-Key':uuid()}
    if(op!=='login')h.Authorization='Bearer '+token
    const began=Date.now()
    const r=http.request(body?'POST':'GET',base+path,body?JSON.stringify(body):null,{headers:h,timeout:'12s'})
    const t=Date.now(), d=data(r)
    const ok=!!d&&Boolean({
      login:d.accessToken&&d.role==='STUDENT',
      hot:d.current?.versionId==='1'&&!d.favorite&&!/"(expected|answer|feedback|correct)":/.test(r.body),
      rank:!d.degraded&&d.self?.nickname===login&&d.self.score===1&&d.items?.length>0&&
        d.items.every((row,i)=>row.rank===i+1&&row.score===1),
      paper:d.attemptId&&d.state==='RUNNING',close:d.state==='FINISHED'
    }[op])
    console.log(JSON.stringify({op,n,t,began,ms:r.timings.duration,ok,status:r.status}))
    return d
  }
  for(const n of sizes){
    for(const [op,path,count] of (__ENV.C2?cases.slice(-1):cases)){
      if(__VU<=n){
        if(Date.now()<start)sleep((start-Date.now())/1000)
        const repeats=__ENV.DEEP?({login:10,hot:200,rank:200,paper:4})[op]:count
        for(let i=0;i<(__ENV.SMOKE?2:repeats);i++){
          const body=op==='login'?{login,password}:op==='paper'?
            {source:'RANDOM',filter:{exam:'MATH_1',syllabusYear:2027},count:5}:null
          const d=call(op,n,path,body)
          if(op==='paper'&&d?.attemptId)call('close',n,'/attempts/'+d.attemptId+'/finish',{})
        }
      }
      start+=__ENV.SMOKE?800:__ENV.DEEP?5000:n===4?2000:n===16?3000:4500
    }
  }
}
