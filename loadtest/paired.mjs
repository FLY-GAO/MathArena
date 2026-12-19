// 两个独立项目都就绪后才计时。交替施压，不让两套压测流量相互竞争。
import {fork} from 'node:child_process'
import assert from 'node:assert/strict'
const suffix=process.argv[2]
assert.match(suffix,/^[0-9]{1,3}$/)
const mode=process.argv[3]
if(mode)assert.match(mode,/^c(trace|focus|offset)$/)
const names=mode?[mode==='coffset'?'cgroup':'cplain',mode]:['bcontrol','bfinal']
const workers=names.map(name=>fork('loadtest/run.mjs',[name+suffix,mode?'--phase-c':'--deep'],{windowsHide:true}))
const waiting=new Set()
let pos=0
const sequence=[0,1,1,0,0,1]
let active=false
function next(){
  if(active)return
  if(pos===sequence.length){
    workers.forEach(w=>w.send('stop'))
    active=true
    return
  }
  if(pos===0&&waiting.size!==2)return
  const i=sequence[pos]
  if(!waiting.delete(i))return
  active=true
  workers[i].send(1+Math.floor(pos/2))
}
workers.forEach((w,i)=>{
  w.on('message',msg=>{
    if(msg.waiting)waiting.add(i)
    if(msg.done){
      assert.equal(i,sequence[pos])
      pos++
      active=false
    }
    next()
  })
  w.once('exit',code=>{
    if(code!==0){
      process.exitCode=1
      for(const other of workers)if(other.connected)other.disconnect()
    }
  })
})
