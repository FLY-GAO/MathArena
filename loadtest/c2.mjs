// 用相同的镜像、独立的项目和数据卷。各轮轮换顺序，不同组的负载不重叠。
import {fork} from 'node:child_process'
import assert from 'node:assert/strict'
import {once} from 'node:events'
const [suffix,variant,reverse]=process.argv.slice(2)
if(reverse)assert.ok(variant&&reverse==='--reverse')
assert.match(suffix,/^[0-9]{1,3}$/)
const c23=/^(std-pack|ack-pack|std-smart|pack-smart|ack-smart)$/.test(variant)
const c22=c23||['ack','pack'].includes(variant)
const c21=c22||['copy','short','wide','mixed'].includes(variant)
if(variant&&!c21)assert.match(variant,/^(delay|pump|solo|skip|drain)$/)
const names=c23?variant.split('-'):variant?[c22?'std':c21?'ref':'base',variant]:['base','delay','pump','solo']
const order=variant?[0,1,1,0,0,1]:[0,1,2,3,3,2,1,0,2,0,3,1]
if(reverse)order.reverse()
const workers=names.map((n,i)=>fork('loadtest/run.mjs',['d'+n+suffix,c23?'--phase-c23':c22?'--phase-c22':c21?'--phase-c21':'--phase-c2',String(i)],{windowsHide:true}))
const exits=workers.map(w=>once(w,'exit').then(([code])=>code))
function expect(w,name){
  return new Promise((resolve,reject)=>{
    function cleanup(){w.off('message',message);w.off('exit',exit)}
    function exit(){cleanup();reject(Error('worker stopped before '+name))}
    function message(msg){if(msg[name]){cleanup();resolve(msg[name])}}
    if(!w.connected)return exit()
    w.on('message',message);w.once('exit',exit)
  })
}
try {
  await Promise.all(workers.map(w=>expect(w,'waiting')))
  for(const [pos,index] of order.entries()){
    const w=workers[index], round=1+Math.floor(pos/names.length)
    const done=expect(w,'done')
    w.send(round)
    assert.equal(await done,round)
  }
}finally{
  for(const w of workers)if(w.connected){
    w.on('message',msg=>{if(msg.waiting&&w.connected)w.send('stop')})
    w.send('stop')
  }
  const codes=await Promise.all(exits)
  if(codes.some(c=>c!==0))process.exitCode=1
}
