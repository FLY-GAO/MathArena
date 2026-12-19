import {execFileSync} from 'node:child_process'
import {writeFileSync,existsSync,readFileSync} from 'node:fs'
import {resolve} from 'node:path'
import {randomUUID,createHash} from 'node:crypto'
import {setTimeout as sleep} from 'node:timers/promises'
import assert from 'node:assert/strict'

async function client(mode){
  const login='f'+randomUUID().replaceAll('-','').slice(0,20),password=randomUUID()
  const headers={Origin:'http://127.0.0.1:18090','Content-Type':'application/json'}
  async function call(path,body){
    const r=await fetch('http://web/api/v1'+path,{method:body?'POST':'GET',body:JSON.stringify(body),
      headers:{...headers,'Idempotency-Key':randomUUID()},signal:AbortSignal.timeout(12000)})
    const b=await r.json()
    assert.equal(b.code,'OK')
    return b.data
  }
  await call('/auth/register',{login,password,nickname:login})
  headers.Authorization='Bearer '+(await call('/auth/login',{login,password})).accessToken
  const pages=[]
  for(const cursor of [0,100,200,256]){
    const board=await call('/rankings?type=ELO&exam=MATH_1&period=ALL&limit=100&cursor='+cursor)
    assert.equal(board.degraded,mode==='outage')
    assert.ok(!board.self)
    assert.equal(board.nextCursor,cursor<200?''+(cursor+100):undefined)
    pages.push(...board.items)
  }
  assert.equal(pages.length,256)
  assert.equal(new Set(pages.map(p=>p.nickname)).size,256)
  assert.ok(pages.every((p,i)=>p.rank===i+1&&p.score===1200))
  if(mode==='outage'){
    for(let i=0;i<16;i++){
      const p=await call('/practices',{source:'RANDOM',filter:{exam:'MATH_1',syllabusYear:2027},count:5})
      const receipt=await call('/attempts/'+p.attemptId+'/finish',{})
      assert.equal(receipt.state,'FINISHED')
    }
  }
  console.log(createHash('sha256').update(JSON.stringify(pages)).digest('hex'))
}
async function run(label){
  assert.match(label,/^after256[a-z0-9]{0,6}$/)
  const project='matharena-perf-'+label,folder='loadtest/results/'+label
  const file=folder+'/recovery.txt'
  assert.ok(!existsSync(file)&&readFileSync(folder+'/1-audit.tsv','utf8').includes('256\t256\t0\t0\t128'))
  const docker=(args,input)=>execFileSync('docker',args,{input,encoding:'utf8',windowsHide:true,timeout:120000}).trim()
  const dc=(...args)=>docker(['compose','--env-file','deploy/perf.env','-f','docker-compose.yml','-f','deploy/compose.perf.yml','-p',project,...args])
  const cfg=JSON.parse(dc('config','--format','json'))
  assert.ok(cfg.networks.default.internal&&!cfg.services.web.ports?.length&&cfg.services.app.environment.MA_DATABASE==='matharena_perf')
  const counts=()=>dc('exec','-T','mysql','sh','-ec',
    'MYSQL_PWD=$(cat /run/db/password) mysql -N -B -umatharena matharena_perf -e "SELECT COUNT(*),SUM(state=\'DONE\'),(SELECT COUNT(*) FROM consumed_event),(SELECT COUNT(*) FROM failed_delivery),SUM(sends) FROM outbox_event"')
  const lines=['mode board_sha256 events done consumed dead sends']
  function test(mode){
    const hash=docker(['run','--rm','--network',project+'_default','--mount','type=bind,src='+resolve('loadtest')+',dst=/suite,readonly','node:24-alpine','node','/suite/recovery.mjs','client',mode])
    const row=counts()
    lines.push([mode,hash,row].join(' '))
    writeFileSync(file,lines.join('\n')+'\n')
    return {hash,row}
  }
  try{
    dc('up','--no-build','-d','--wait')
    const normal=test('normal')
    assert.ok(normal.row.startsWith('128\t128\t128\t0\t'))
    dc('stop','rabbit','redis')
    const down=test('outage')
    assert.equal(down.hash,normal.hash)
    assert.ok(down.row.startsWith('144\t128\t128\t0\t'))
    dc('start','rabbit','redis')
    for(let i=0;i<60&&!counts().startsWith('144\t144\t144\t0\t');i++)await sleep(1000)
    const back=test('restored')
    assert.equal(back.hash,normal.hash)
    assert.ok(back.row.startsWith('144\t144\t144\t0\t'))
    console.log(lines.join('\n'))
  }finally{dc('stop')}
}
if(process.argv[2]==='client')await client(process.argv[3])
else await run(process.argv[2])
