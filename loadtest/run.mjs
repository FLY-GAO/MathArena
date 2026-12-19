import {execFileSync,spawn} from 'node:child_process'
import {writeFileSync as write,readFileSync, mkdirSync,existsSync,createWriteStream} from 'node:fs'
import {gzipSync} from 'node:zlib'
import {source} from './source.mjs'
import {phaseC} from './phase-c.mjs'
import {resolve} from 'node:path'
import {setTimeout as sleep} from 'node:timers/promises'
import assert from 'node:assert/strict'
import {once} from 'node:events'

const label=process.argv[2]
const extended=process.argv[3]==='--extended'
const c23=process.argv[3]==='--phase-c23'
const overlap=c23&&process.env.MA_C23_SERIAL!=='1'
const c22=c23||process.argv[3]==='--phase-c22'
const c21=c22||process.argv[3]==='--phase-c21'
const rates=c23?(overlap?'40,40,40':'20,40,160'):process.env.MA_C22_RATES||'80,80,80'
if(c22)assert.match(rates,/^(20|40|80|160)(,(20|40|80|160)){2}$/)
const c2=c21||process.argv[3]==='--phase-c2'
const c=c2||process.argv[3]==='--phase-c'
const smoke=c&&label.startsWith('csmoke')
const paths=c&&label.startsWith('cpaths')
if(c)process.env.MA_DUEL_SECONDS=paths?'10':'600'
const deep=c||process.argv[3]==='--deep'
assert.match(label,c23?/^d(std|ack|pack|smart)[0-9]{1,3}$/:c22?/^d(std|ack|pack)[0-9]{1,3}$/:c21?/^d(ref|copy|short|wide|mixed)[0-9]{1,3}$/:c2?/^d(base|delay|pump|solo|skip|drain)[0-9]{1,3}$/:c?/^c(smoke|paths|plain|trace|focus|group|offset)[0-9]{1,3}$/:deep?/^b(base|sql|pool|final|control)[0-9]{0,3}$/:/^(before|after)[a-z0-9]{0,10}$/)
delete process.env.MA_PERF_PROBE
process.env.MA_DEEP=String(deep)
process.env.MA_PERF_POOL=deep&&label.startsWith('bpool')?'24':/^d(wide|mixed)/.test(label)?'16':'12'
assert.equal(extended,label.startsWith('after256'),'use after256... --extended for 256 users')
delete process.env.MA_PERF_SOURCE
const project='matharena-perf-'+label
const dir='loadtest/results/'+(c23?'phase-c23/':c22?'phase-c22/':c21?'phase-c21/':c2?'phase-c2/':c?'phase-c/':deep?'phase-b/':'')+label
const dc=['compose','--env-file','deploy/perf.env','-f','docker-compose.yml','-f','deploy/compose.perf.yml','-p',project]
if(c2){
  process.env.MA_C2_MODE=label.slice(1).replace(/[0-9]/g,'')
  const net=Number(label.match(/[0-9]+$/)[0])*8+(c21?6+Number(!label.startsWith('dref')):['base','delay','pump','solo','skip','drain'].indexOf(process.env.MA_C2_MODE))
  if(c23)assert.match(process.argv[4],/^[01]$/)
  const subnet=c22?Number(label.match(/[0-9]+$/)[0])*2+(c23?Number(process.argv[4]):Number(!label.startsWith('dstd'))):net
  process.env.MA_C2_SUBNET='10.'+((c23?241:c22?233:200)+Math.floor(subnet/256))+'.'+(subnet%256)+'.0/28'
  process.env.MA_C2_CONSUMERS=label.startsWith('dsolo')?'1':'2'
  dc.push('-f','deploy/compose.c2.yml')
}
function docker(args,input,timeout=180000){
  return execFileSync('docker',args,{input,encoding:'utf8',timeout,maxBuffer:64*1024*1024,windowsHide:true})
}
const compose=(...args)=>docker([...dc,...args])
async function drained(){
  for(let j=0;j<40;j++){
    if(sql("SELECT COUNT(*) FROM outbox_event WHERE state<>'DONE'").trim().endsWith('\n0'))return
    await sleep(500)
  }
  throw Error('outbox did not drain')
}
const config=JSON.parse(compose('config','--format','json'))
const {app,web,mysql,rabbit}=config.services
assert.ok(config.networks.default.internal&&!web.ports?.length&&app.environment.MA_DATABASE==='matharena_perf'
  &&mysql.environment.MYSQL_DATABASE==='matharena_perf'&&rabbit.environment.RABBITMQ_DEFAULT_VHOST==='/matharena-perf')
assert.ok(Object.values(config.volumes).every(v=>!v.external&&v.name.startsWith(project+'_')))
assert.ok(!existsSync(dir)&&!compose('ps','-aq').trim()&&!docker(['volume','ls','-q','--filter','name='+project+'_']).trim(),'use new label')
mkdirSync(dir,{recursive:true})
if(c23)write(dir+'/plan.txt',(overlap?'mixed':'serial')+' '+rates+'\n')
const sql=(query,root=false)=>docker([...dc,'exec','-T','mysql','sh','-ec',
  root?'MYSQL_PWD=$(cat /run/rootdb/password) mysql -B -uroot matharena_perf':
       'MYSQL_PWD=$(cat /run/db/password) mysql -B -umatharena matharena_perf'],query)
const digest=()=>sql(`SELECT DIGEST_TEXT,COUNT_STAR,SUM_TIMER_WAIT DIV 1000000000 AS total_ms,
SUM_LOCK_TIME DIV 1000000000 AS lock_ms,SUM_ROWS_EXAMINED, SUM_ERRORS
FROM performance_schema.events_statements_summary_by_digest WHERE SCHEMA_NAME='matharena_perf'
ORDER BY SUM_TIMER_WAIT DESC LIMIT 80;
SHOW GLOBAL STATUS WHERE Variable_name IN ('Innodb_row_lock_waits','Innodb_row_lock_time','Threads_connected','Slow_queries');`,true)
const redis=()=>compose('exec','-T','redis','sh','-ec','REDISCLI_AUTH=$(cat /run/cache/password) redis-cli INFO commandstats')
const {context,sha}=c?phaseC(label,source(label),dir):source(label)
process.env.MA_PERF_SOURCE='./'+context
const k6='grafana/k6:1.3.0', node='node:24-alpine'
const args=['run','--rm','--network',project+'_default','--mount','type=bind,src='+resolve('loadtest')+',dst=/suite,readonly']
function drive(file,cmd){
  const r=spawn('docker',[...args,...cmd],{windowsHide:true})
  const buf=[]
  r.stdout.on('data',b=>buf.push(b))
  r.stderr.pipe(process.stderr,{end:false})
  return new Promise((ok,no)=>r.once('close',code=>{
    write(file+'.jsonl.gz',gzipSync(Buffer.concat(buf)))
    code===0?ok():no(Error('driver exit '+code))
  }))
}
// 专用只读连接，每 50 ms 只保存表级等待边数量，禁止记录行值或事务原文。
function sampleLocks(file){
  const r=spawn('docker',[...dc,'exec','-T','mysql','sh','-ec',
    'MYSQL_PWD=$(cat /run/rootdb/password) mysql -BN --unbuffered -uroot matharena_perf'],{windowsHide:true})
  const out=createWriteStream(file)
  r.stdout.pipe(out)
  r.stderr.pipe(process.stderr,{end:false})
  const done=new Promise(ok=>r.once('close',ok))
  const timer=setInterval(()=>{if(r.stdin.writable&&!r.stdin.writableNeedDrain)r.stdin.write(
    "SELECT UNIX_TIMESTAMP(UTC_TIMESTAMP(3))*1000,COALESCE(l.OBJECT_NAME,'none'),COUNT(w.REQUESTING_ENGINE_LOCK_ID) FROM (SELECT 1) AS a LEFT JOIN performance_schema.data_lock_waits w ON TRUE LEFT JOIN performance_schema.data_locks l ON l.ENGINE=w.ENGINE AND l.ENGINE_LOCK_ID=w.REQUESTING_ENGINE_LOCK_ID GROUP BY l.OBJECT_NAME;\n")},50)
  return async()=>{clearInterval(timer);r.stdin.end();assert.equal(await done,0,'lock sampler')}
}
let stats
try {
  const build=spawn('docker',[...dc,'up','--build','-d','--wait'],{windowsHide:true})
  const out=createWriteStream(dir+'/build.txt')
  build.stdout.pipe(out,{end:false});build.stderr.pipe(out,{end:false})
  assert.equal(await new Promise(ok=>build.once('close',ok)),0,'see build.txt')
  out.end()
  if(c2){
    compose('exec','-T','rabbit','rabbitmq-plugins','enable','rabbitmq_prometheus')
    write(dir+'/mode.txt',process.env.MA_C2_MODE+' consumers='+process.env.MA_C2_CONSUMERS+'\n')
  }
  const ids=compose('ps','-q').trim().split(/\s+/)
  const versions=[...ids.map(id=>docker(['inspect','--format','{{.Image}}',id]).trim()),k6,node]
  write(dir+'/env.txt',sha+'\npool='+process.env.MA_PERF_POOL+'\n'+docker(['info','--format','{{.OperatingSystem}} {{.ServerVersion}} {{.NCPU}} {{.MemTotal}} {{.Architecture}}'])+
    docker(['compose','version'])+docker(['image','inspect','--format','{{.Id}} {{.RepoTags}} {{.RepoDigests}}',...versions])+
    compose('exec','-T','app','sh','-c','java -version 2>&1; grep -m1 "model name" /proc/cpuinfo')+
    sql('SELECT VERSION(),(SELECT COUNT(*) FROM question) questions,(SELECT COUNT(*) FROM account) accounts;'))
  const since=new Date().toISOString()
  stats=spawn('docker',['stats','--format','{{.Name}},{{.CPUPerc}},{{.MemUsage}}',...ids],{windowsHide:true})
  const stream=createWriteStream(dir+'/containers.csv')
  stats.stdout.setEncoding('utf8')
  stats.stdout.on('data',s=>{for(const line of s.replace(/\x1b\[[0-9;]*[a-zA-Z]/g,'').split(/\r?\n/))
    if(line)stream.write(Date.now()+','+line+'\n')})
  stats.on('close',()=>stream.end())
  try{
    let aborted=false
    for(let i=1;i<=(extended||smoke?1:3);i++){
      if(process.send){
        process.send({waiting:i})
        const [round]=await once(process,'message')
        if(c2&&round==='stop'){aborted=true;break}
        assert.equal(round,i)
      }
      const p=dir+'/'+i
      const httpLoad=()=>drive(p+'-http',[...(overlap?['-e','C23_MIXED=1']:[]),...(c22?['-e','C22_RATE='+rates.split(',')[i-1]]:c2?['-e','C2=1']:[]),...(smoke?['-e','SMOKE=1']:[]),...(deep?['-e','DEEP=1']:[]),'-e','K6_NO_USAGE_REPORT=true',k6,'run','--quiet','--summary-mode=disabled','--log-format','raw','--log-output','stdout',c22?'/suite/c22.js':'/suite/http.js'])
      if(!extended&&!paths){
        console.log(label,i,'HTTP',new Date())
        if(!overlap)await httpLoad()
        if(c2&&!overlap)await drained()
        write(p+'-redis.txt',redis())
        write(p+'-sql.tsv',digest())
      }
      console.log(label,i,'PVP',new Date())
      const extra=c?['-e','C_ROUND='+i,...(smoke?['-e','SMOKE=1']:[]),
        ...(paths?['-e','SMOKE=1','-e','C_PATHS=1']:[]),
        ...(/^c(group|offset)/.test(label)?['-e','FINISH_PLAN='+label.replace(/[0-9]/g,'')]:[])]:[]
      const stopSampling=c?sampleLocks(p+'-locks.tsv'):null
      try{
        const game=drive(p+'-arena',[...(overlap?['--network-alias','arena-clock','-e','C23_MIXED=1']:[]),...extra,...(deep?['-e','DEEP=1']:[]),...(extended||deep?['-e','EXTENDED=1']:[]),node,'node','/suite/arena.mjs'])
        const results=await Promise.allSettled(overlap?[game,httpLoad()]:[game])
        for(const r of results)if(r.status==='rejected')throw r.reason
      }finally{await stopSampling?.()}
      if(c2)await drained()
      for(let j=0;!c2&&j<30;j++){
        if(sql("SELECT COUNT(*) FROM outbox_event WHERE state<>'DONE'").trim().endsWith('\n0'))break
        await sleep(1000)
      }
      write(p+'-events.tsv',sql('SELECT event_type,attempt_id,outbox_event.state,sends,failures,UNIX_TIMESTAMP(created_at)*1000 created,UNIX_TIMESTAMP(completed_at)*1000 done,UNIX_TIMESTAMP(closed_at)*1000 closed FROM outbox_event LEFT JOIN duel_room ON attempt_id=id ORDER BY created_at'))
      write(p+'-audit.tsv',sql(readFileSync(paths?'loadtest/c-paths.sql':'loadtest/audit.sql','utf8')))
      write(p+'-all.tsv',digest())
      if(c&&!paths)write(p+'-checks.tsv',sql(readFileSync(c23?'loadtest/c23-audit.sql':'loadtest/c-audit.sql','utf8')))
      console.log(readFileSync(p+'-audit.tsv','utf8'))
      if(process.send)process.send({done:i})
    }
    if(process.send&&!aborted){
      const [stop]=await once(process,'message')
      assert.equal(stop,'stop')
    }
  }finally{
    stats.kill()
    const logs=compose('logs','--no-log-prefix','--since',since,'app').split(/\r?\n/)
    write(dir+'/probe.csv',logs.filter(l=>l.startsWith('PERF,')).join('\n'))
    if(deep)write(dir+'/timing.csv',logs.filter(l=>/^(LOGIN|POOL),/.test(l)).join('\n'))
    if(c)write(dir+'/spans.csv',logs.filter(l=>/^(SPAN|SQLERR),/.test(l)).join('\n'))
    if(c2&&existsSync(dir+'/1-events.tsv')){
      const lookup=new Map(sql("SELECT event_id,attempt_id FROM outbox_event").trim().split(/\r?\n/).slice(1).map(l=>l.split('\t')))
      const rows=logs.filter(l=>/^(PUB|CON|BACK|GATE),/.test(l)).map(l=>{
        if(!l.startsWith('CON,'))return l
        const parts=l.split(',');parts[1]=lookup.get(parts[1])??'missing';return parts.join(',')
      })
      write(dir+'/settlement.csv',rows.join('\n'))
    }
    write(dir+'/warnings.txt',logs.filter(l=>/ WARN | ERROR |PERF_ERROR/.test(l)).map(l=>l.slice(0,145)).join('\n'))
  }
}finally{
  compose('stop')
  if(process.connected)process.disconnect()
}
