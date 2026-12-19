import { account,docker } from './bank.mjs'
import assert from 'node:assert/strict'
import { setTimeout as sleep } from 'node:timers/promises'

const {call:admin}=await account(true)
const {call:s}=await account()
const stats=()=>admin('/admin/cache-stats')
const read=async id=>{
  const data=await s('/questions/'+id)
  assert.equal(data.questionId,String(id))
  assert.doesNotMatch(JSON.stringify(data),/"(expected|steps|explanation|feedback|myValue)":/)
}
const inspect=id=>docker(['exec','-T','redis','sh','-c',
  'REDISCLI_AUTH=$(cat /run/cache/password) redis-cli --raw GET ma:test:v1:bank:public:'+id]).trim()
const ready=async()=>{
  for(let i=0;i<90;i++){
    try {
      if((await fetch('http://127.0.0.1:18089/health/ready',{signal:AbortSignal.timeout(3000)})).ok) return
    }catch{}
    await sleep(1000)
  }
  throw Error('test stack not ready')
}
await read(1)
if(!inspect(1)){
  docker(['restart','app'])
  await ready()
  await read(1)
}
const raw=inspect(1)
assert.equal(JSON.parse(raw).versionId,'1')
assert.doesNotMatch(raw,/"(expected|steps|explanation|feedback|myValue|favorite)":/)
docker(['restart','app'])
await ready()
await read(1)
await read(1)
const hits=await stats()
assert.ok(hits.redisHits>0 && hits.localHits>0)
for(let i=0;i<8;i++)await s('/questions/900000000','GET',undefined,404)
assert.deepEqual(await stats(),hits)
assert.equal(inspect(900000000),'')
console.log('PASS Redis, Caffeine, public data only, unknown IDs skipped',hits)
try {
  docker(['stop','redis'])
  await read(2)
  const filter={exam:'MATH_1',syllabusYear:2027}
  const {attemptId}=await s('/practices','POST',{source:'FREE',filter,count:1,questionIds:['2']})
  const receipt=await s('/attempts/'+attemptId+'/items/1/answers','POST',{value:'8'})
  assert.equal(receipt.feedback.verdict,'CORRECT')
  assert.equal((await stats()).redisHits,hits.redisHits)
  console.log('PASS cold read and graded submission with Redis stopped')
} finally {
  docker(['start','redis'])
  await ready()
}
await sleep(11000)
await read(3)
assert.ok(inspect(3))
console.log('PASS Redis restored and cache available')
