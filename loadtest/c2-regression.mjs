import assert from 'node:assert/strict'
import {cpSync,readFileSync,writeFileSync,mkdtempSync,mkdirSync} from 'node:fs'
import {execFileSync,spawn} from 'node:child_process'
import {once} from 'node:events'
import {source} from './source.mjs'
import {resolve} from 'node:path'
import {applyShort,applyPair,applyAdaptive} from './phase-c.mjs'

export function stageCandidate(drain=false,control=false,short=false,pack=false,adaptive=false){
  const base=source('dbase')
  assert.equal(base.sha,'a67143f45186d2a7aaf7a58beb3eb29bc16209bd96b42c789ede1c6413cf6d96')
  if(control){
    process.env.MA_C2_SOURCE='./'+base.context
    return
  }
  const dir=mkdtempSync('.perf-source-')
  for(const name of ['src','Dockerfile','.dockerignore','pom.xml'])cpSync(base.context+'/'+name,dir+'/'+name,{recursive:true})
  if(short){
    applyShort(dir)
    process.env.MA_C2_SOURCE='./'+dir
    return
  }
  const path=dir+'/src/main/java/cn/matharena/messaging/Delivery.java'
  if(pack){
    applyPair(dir)
    const tests=dir+'/src/test/java/cn/matharena/messaging'
    mkdirSync(tests,{recursive:true})
    if(adaptive){
      applyAdaptive(dir)
      cpSync('loadtest/probe/DispatchPolicyTest.java',tests+'/DispatchPolicyTest.java')
    }else cpSync('loadtest/probe/ClaimPairTest.java',tests+'/ClaimPairTest.java')
  }
  const old=readFileSync(path,'utf8')
  const method=readFileSync('loadtest/c2-confirm.java.txt','utf8')
  if(drain){
    execFileSync('git',['-c','core.autocrlf=false','apply',resolve('loadtest/c2-drain.patch')],{cwd:dir,windowsHide:true,env:{...process.env,GIT_CEILING_DIRECTORIES:resolve('.')}})
    const candidate=readFileSync(path,'utf8')
    assert.ok(candidate.includes(method.trim())&&candidate.includes('i>=2 && "DUEL_FINISHED".equals(e.type())'))
  }else{
    const data=old.replace('int seconds=failure==null?30:', 'if(failure==null){confirmed(e);continue;}\n            int seconds=')
      .replace('public void consume(String id) {',method+'\n    public void consume(String id) {')
    assert.ok(data.includes('confirmed(e);continue;')&&data.includes('private int confirmed(Event e)'))
    writeFileSync(path,data)
  }
  process.env.MA_C2_SOURCE='./'+dir
}

// 专用回归库内克隆表结构。两条连接在同一条测试行上验证跳锁、回滚、租约与 DONE 保护。
export async function race(compose,save,pack=false){
  assert.ok(compose.includes('matharena-perf-c2-regress'))
  const args=[...compose,'exec','-T','mysql','sh','-ec',
    'MYSQL_PWD=$(cat /run/db/password) mysql -BN --unbuffered -umatharena matharena_test']
  const run=input=>execFileSync('docker',args,{input,encoding:'utf8',windowsHide:true,timeout:15000}).trim()
  const method=readFileSync('loadtest/c2-confirm.java.txt','utf8')
  const update=method.split('"""')[1].replaceAll('outbox_event','c2_probe')
    .replace('?',"'probe'").replaceAll('?',"'owned'")
  run("CREATE TABLE IF NOT EXISTS c2_probe LIKE outbox_event; INSERT INTO c2_probe(event_id,event_type,attempt_id,state,lease) VALUES('probe','TEST',1,'SENDING','owned') ON DUPLICATE KEY UPDATE state='SENDING',lease='owned';")
  const check=()=>run("SET SESSION innodb_lock_wait_timeout=1;"+update+";SELECT ROW_COUNT(),state FROM c2_probe WHERE event_id='probe';")
  for(const ending of ['ROLLBACK','COMMIT']){
    run("SET timestamp=1800000000; UPDATE c2_probe SET next_at=UTC_TIMESTAMP(3)+INTERVAL 20 SECOND WHERE event_id='probe';")
    const child=spawn('docker',args,{windowsHide:true})
    const done=once(child,'close')
    child.stdin.write("START TRANSACTION; UPDATE c2_probe SET state='DONE' WHERE event_id='probe'; SELECT 'held';\n")
    try{
      const held=await Promise.race([once(child.stdout,'data'),done.then(()=>{throw Error('lock holder exited')}),
        new Promise((_,no)=>setTimeout(()=>no(Error('lock timeout')),12000).unref())])
      assert.equal(held[0].toString().trim(),'held')
      assert.equal(check(),'0\tSENDING')
    }finally{
      child.stdin.end(ending+';\n')
      assert.equal((await done)[0],0)
    }
    if(ending==='ROLLBACK'){
      // 仅推进短连接内的 SQL 时钟，模拟没有任何补写、只靠 SENDING 到期被重新领取。
      const eligible="SELECT event_id FROM c2_probe WHERE state IN ('PENDING','RETRY','SENDING','SENT') AND next_at<=UTC_TIMESTAMP(3) ORDER BY next_at LIMIT 1 FOR UPDATE SKIP LOCKED;"
      assert.equal(run('SET timestamp=1800000019; '+eligible),'')
      assert.equal(run('SET timestamp=1800000020; '+eligible),'probe')
      save('PASS rollback without write-back: not due at 19 s, eligible at 20 s (session clock)')
      assert.equal(check(),'1\tSENT')
      run("UPDATE c2_probe SET state='SENDING' WHERE event_id='probe';")
    }else assert.equal(check(),'0\tDONE')
    save('PASS skip locked and '+ending)
  }
  run("UPDATE c2_probe SET state='SENDING',lease='replacement' WHERE event_id='probe';")
  assert.equal(check(),'0\tSENDING')
  save('PASS stale lease cannot overwrite replacement')
  if(pack){
    const src=readFileSync(process.env.MA_C2_SOURCE+'/src/main/java/cn/matharena/messaging/Delivery.java','utf8')
    const release=src.split('private void releaseUnused')[1].split('"""')[1].replaceAll('outbox_event','c2_probe')
      .replace('?',"'probe'").replace('?',"'owned'")
    for(const [state,lease,sends,expected] of [
      ['SENDING','replacement',1,0],['DONE','owned',1,0],['RETRY','owned',1,0],
      ['SENDING','owned',2,0],['SENDING','owned',1,1]]){
      const sql="UPDATE c2_probe SET state='"+state+"',lease='"+lease+"',sends="+sends+" WHERE event_id='probe';"
      const result=run(sql+release+";SELECT ROW_COUNT(),state,sends,IFNULL(lease,'-') FROM c2_probe WHERE event_id='probe';")
      assert.equal(result,(expected?[1,'PENDING',0,'-']:[0,state,sends,lease]).join('\t'))
    }
    save('PASS release only unused first-send lease, preserve DONE, RETRY, replaced lease and later attempts')
  }
}
