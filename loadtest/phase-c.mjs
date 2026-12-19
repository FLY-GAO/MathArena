import {cpSync,readFileSync,writeFileSync,mkdtempSync,mkdirSync} from 'node:fs'
import {createHash} from 'node:crypto'
import assert from 'node:assert/strict'
import {execFileSync} from 'node:child_process'
import {resolve} from 'node:path'

export function applyPair(context){
  assert.match(context,/^\.perf-source-[a-zA-Z0-9]{6}$/)
  execFileSync('git',['-c','core.autocrlf=false','apply',resolve('loadtest/c22-pair.patch')],
    {cwd:context,windowsHide:true,env:{...process.env,GIT_CEILING_DIRECTORIES:resolve('.')}})
}

// 以两条合领为基底，压测和独立回归复用同一份策略。
export function applyAdaptive(context){
  assert.match(context,/^\.perf-source-[a-zA-Z0-9]{6}$/)
  execFileSync('git',['-c','core.autocrlf=false','apply',resolve('loadtest/c23-adaptive.patch')],
    {cwd:context,windowsHide:true,env:{...process.env,GIT_CEILING_DIRECTORIES:resolve('.')}})
  cpSync('loadtest/probe/DispatchPolicy.java',context+'/src/main/java/cn/matharena/messaging/DispatchPolicy.java')
}

export function applyShort(context){
  assert.match(context,/^\.perf-source-[a-zA-Z0-9]{6}$/)
  execFileSync('git',['-c','core.autocrlf=false','apply',resolve('loadtest/c21-short.patch')],
    {cwd:context,windowsHide:true,env:{...process.env,GIT_CEILING_DIRECTORIES:resolve('.')}})
}

// 固定历史 B 版本。在独立构建目录插入计时点，锚点发生歧义立即停止。
export function phaseC(label,base,dir){
  assert.equal(base.sha,'a67143f45186d2a7aaf7a58beb3eb29bc16209bd96b42c789ede1c6413cf6d96')
  if(label.startsWith('cplain'))return base
  const context=mkdtempSync('.perf-source-')
  for(const f of ['pom.xml','.dockerignore','src'])cpSync('backend/'+f,context+'/'+f,{recursive:true})
  mkdirSync(context+'/probe')
  const root=context+'/src/main/java/cn/matharena/'
  mkdirSync(root+'perf')
  const c2=label.startsWith('d')
  const adaptive=label.startsWith('dsmart')
  const c22=adaptive||/^d(std|ack|pack)/.test(label)
  const c21=c22||/^d(ref|copy|short|wide|mixed)/.test(label)
  const pack=adaptive||label.startsWith('dpack')
  if(pack)applyPair(context)
  if(adaptive)applyAdaptive(context)
  const short=label.startsWith('dshort')
  if(short)applyShort(context)
  const focus=c2||label.startsWith('cfocus')
  let probe=readFileSync('loadtest/probe/StageTrace.java','utf8')
  if(focus){
    // 仅诊断交卷，跳过其他请求、无关推送和后台任务。
    probe=probe.replace('if(tag==null||','if(tag==null||!tag.contains("-finish-")||')
               .replace('var tag=parent==null?', 'if(parent==null)return task;var tag=parent==null?')
    assert.ok(probe.includes('!tag.contains')&&probe.includes('if(parent==null)return task;'))
  }
  if(c21){
    // Hikari 回调的持有时间按毫秒取整。额外按单调时钟记录每次借用与归还，保留亚毫秒读。
    probe=probe.replace('s.wait+=ns;s.calls++;','s.wait+=ns;s.calls++;mark("borrow"+s.calls);')
      .replace('if(s!=null)s.held+=ms;', 'if(s!=null){s.held+=ms;mark("release"+s.calls);}')
    assert.ok(probe.includes('mark("borrow"')&&probe.includes('mark("release"'))
  }
  writeFileSync(root+'perf/StageTrace.java',probe)
  const hash=createHash('sha256').update(base.sha).update(readFileSync(root+'perf/StageTrace.java'))
  if(adaptive)hash.update(readFileSync(root+'messaging/DispatchPolicy.java'))
  if(c2){
    cpSync('loadtest/probe/SettlementProbe.java',root+'perf/SettlementProbe.java')
    hash.update(readFileSync(root+'perf/SettlementProbe.java'))
  }
  function modify(file,changes,target=file){
    let data=readFileSync(file,'utf8')
    data=data.replace(/^(package [^;]+;)/,'$1\nimport cn.matharena.perf.StageTrace;')
    if(c2)data=data.replace('import cn.matharena.perf.StageTrace;', 'import cn.matharena.perf.StageTrace;\nimport cn.matharena.perf.SettlementProbe;')
    for(const [anchor,value,count=1] of changes){
      assert.equal(data.split(anchor).length-1,count,file+' '+anchor)
      data=data.replaceAll(anchor,()=>value)
    }
    hash.update(data)
    writeFileSync(target,data)
  }
  modify('loadtest/probe/PerfProbe.java',[
    ...(c2?[
      ['void report(HikariDataSource ds) {','void report(HikariDataSource ds) { SettlementProbe.flush();'],
      ['int pending=db.queryForObject("SELECT COUNT(*) FROM outbox_event WHERE state<>\'DONE\'",Integer.class);',
       `var snapshot=db.queryForObject("SELECT COUNT(*),COALESCE(TIMESTAMPDIFF(MICROSECOND,MIN(created_at),UTC_TIMESTAMP(3)) DIV 1000,0),COALESCE(SUM(state IN ('PENDING','RETRY')),0) FROM outbox_event WHERE state<>'DONE'",(r,i)->new int[]{r.getInt(1),r.getInt(2),r.getInt(3)});
        int pending=snapshot[0];
        SettlementProbe.queue(pending,snapshot[1],snapshot[2],ready);`]
    ]:[]),
    ['requests.increment();','StageTrace.acquired(ns);requests.increment();'],
    ['heldMs.add(ms);','StageTrace.released(ms);heldMs.add(ms);'],
    ['var pool=ds.getHikariPoolMXBean();','StageTrace.drain();var pool=ds.getHikariPoolMXBean();']
  ],context+'/probe/PerfProbe.java')
  process.env.MA_PERF_PROBE='./'+context+'/probe'
  modify(root+'shared/Commands.java',[
    ['return tx.execute(status -> {','StageTrace.command();return tx.execute(status -> { StageTrace.tx();'],
    ['guard.run();','StageTrace.mark("account");guard.run();'],
    ['if (!saved.isEmpty())','StageTrace.mark("lookup");if (!saved.isEmpty())'],
    ['Object data = operation.get();','Object data = operation.get();StageTrace.mark("business");'],
    ['return Api.ok(data);','StageTrace.mark("receipt");return Api.ok(data);']
  ])
  modify(root+'duel/RoomService.java',[
    ...(label.startsWith('cpaths')?[
      ['.forEach(this::expire);','.forEach(id->{StageTrace.begin("expiry");try{expire(id);}finally{StageTrace.done();}});'],
      ['Room r=rooms.find(id,true);\n            if (!Set.of','StageTrace.tx();Room r=rooms.find(id,true);StageTrace.mark("room");\n            if (!Set.of']
    ]:[]),
    ['Room room=rooms.find(id,true);','Room room=rooms.find(id,true);StageTrace.mark("room");',2],
    ['Instant at=input.at();','StageTrace.mark("check");Instant at=input.at();',short?2:1],
    ...(short?[]:[['Instant finished=finishedAt(id,user);','Instant finished=finishedAt(id,user);StageTrace.mark("check");']]),
    ['var players=rooms.members(r.id());','StageTrace.mark("member");var players=rooms.members(r.id());StageTrace.mark("aggregate");'],
    ['boolean rated="RANKED".equals(r.mode())','StageTrace.mark("last");boolean rated="RANKED".equals(r.mode())'],
    ['signal(r.id(),"FINISHED");','StageTrace.mark("closed");signal(r.id(),"FINISHED");'],
    short?['return Map.of("state",state,"revision",room.revision()+1','StageTrace.mark("advance");return Map.of("state",state,"revision",room.revision()+1']:
      ['room=rooms.find(id,false);\n        }\n        return Map.of("state",room.state()', 'StageTrace.mark("advance");room=rooms.find(id,false);\n        }\n        return Map.of("state",room.state()']
  ])
  modify(root+'realtime/SocketHub.java',[
    ['push.execute(()->{','push.execute(StageTrace.push(()->{'],
    ['}); } catch(RejectedExecutionException','})); } catch(RejectedExecutionException']
  ])
  if(c2){
    modify(root+'messaging/Worker.java',[
      ['@Scheduled(fixedDelay=400,initialDelay=200)',''],
      ['void pump() { jobs.dispatch(); }',`void pump() { if(!SettlementProbe.hold())jobs.dispatch(); }
       @Scheduled(fixedDelay=400,initialDelay=200)
       void pumpSecond(){ if(!"pump".equals(SettlementProbe.mode))pump(); }`],
      ['concurrency="2"','concurrency="${MA_C2_CONSUMERS:2}"'],
      ['try { jobs.consume(id); }',c22?'try { StageTrace.begin("settle");try{long t=System.nanoTime();jobs.consume(id);SettlementProbe.consume(id,t);}finally{StageTrace.done();} }':'try { long t=System.nanoTime();jobs.consume(id);SettlementProbe.consume(id,t); }']
    ])
    const pairCall=adaptive?'claimPair(permit.limit())':'claimPair()'
    modify(root+'messaging/Delivery.java',[
      ...(adaptive?[
        ['var permit=DispatchPolicy.beforeClaim(db.getDataSource(),i);',
         'StageTrace.begin("admit");var permit=DispatchPolicy.beforeClaim(db.getDataSource(),i);StageTrace.mark("limit"+permit.limit());StageTrace.mark("pause"+permit.pauses());StageTrace.mark("initial"+permit.initialWaiters());StageTrace.mark("left"+permit.remainingWaiters());StageTrace.done();']
      ]:[]),
      ...(pack?[
        ['var batch=tx.execute(s->'+pairCall+');','long t0=System.nanoTime();StageTrace.begin("claim");List<Event> batch;try{batch=tx.execute(s->{StageTrace.tx();return '+pairCall+';});for(Event x:batch)StageTrace.mark("evt"+x.attempt());}finally{StageTrace.done();}long t1=System.nanoTime();'],
        ['sentCount++;','if(sentCount>0)t0=t1;sentCount++;long sent=t1;']
      ]:[
      ['Event e=tx.execute(s->claim());','if(SettlementProbe.hold())return; long t0=System.nanoTime();Event e=tx.execute(s->claim());long t1=System.nanoTime(),sent=t1;']]),
      ['broker.send("ma.events"','sent=System.nanoTime();broker.send("ma.events"'],
      ['int seconds=failure==null?', 'long confirmed=System.nanoTime();int seconds=failure==null?'],
      pack?['db.update("""\n                        UPDATE outbox_event SET state=?,cause_code=', 'int changed=db.update("""\n                        UPDATE outbox_event SET state=?,cause_code=']:
      ['db.update("""\n                UPDATE outbox_event SET state=?,cause_code=', 'int changed=db.update("""\n                UPDATE outbox_event SET state=?,cause_code='],
      ['if(failure!=null)return;', 'SettlementProbe.pub(e.attempt(),t0,t1,sent,confirmed,changed);if(failure!=null)return;'],
      ...(c22?[
        ...(pack?[]:[['Event e=tx.execute(s->claim());', 'StageTrace.begin("claim"); Event e;try{e=tx.execute(s->{StageTrace.tx();return claim();});if(e!=null)StageTrace.mark("evt"+e.attempt());}finally{StageTrace.done();}']]),
        ['Event e=lock(id);\n            if(e==null || "DEAD".equals(e.state()) ||','StageTrace.tx();Event e=lock(id);if(e!=null)StageTrace.mark("evt"+e.attempt());\n            if(e==null || "DEAD".equals(e.state()) ||'],
        ['long confirmed=System.nanoTime();','long confirmed=System.nanoTime();StageTrace.begin("write");StageTrace.mark("evt"+e.attempt());int changed;try{'],
        ['SettlementProbe.pub(e.attempt(),','}finally{StageTrace.done();}SettlementProbe.pub(e.attempt(),']
      ]:[]),
      ...(/^d(skip|drain|mixed|ack|pack|smart)/.test(label)?[
        ['int changed=db.update("""',/^d(drain|mixed)/.test(label)?
          'int changed=failure==null&&i>=2&&"DUEL_FINISHED".equals(e.type())?confirmed(e):db.update("""':
          'int changed=failure==null?confirmed(e):db.update("""'],
        ['public void consume(String id) {',readFileSync('loadtest/c2-confirm.java.txt','utf8')+'\n    public void consume(String id) {']
      ]:[]),
      ...(c22?[['int changed=', 'changed=']]:[])
    ])
  }
  if(!focus)modify(root+'messaging/Worker.java',[
    ['void pump() { jobs.dispatch(); }','void pump() { StageTrace.begin("dispatch");try{jobs.dispatch();}finally{StageTrace.done();} }'],
    ['try { jobs.consume(id); }','try { StageTrace.begin("consume");try{jobs.consume(id);}finally{StageTrace.done();} }']
  ])
  if(!focus)modify(root+'messaging/Delivery.java',[
    ['broker.send("ma.events"','StageTrace.mark("send");broker.send("ma.events"'],
    ['if(correlation.getReturned()!=null)','StageTrace.mark("confirm");if(correlation.getReturned()!=null)']
  ])
  modify(root+'shared/Errors.java',[
    ['LoggerFactory.getLogger(Errors.class).error','StageTrace.sqlError(cause);LoggerFactory.getLogger(Errors.class).error']
  ])
  modify(root+'assessment/PracticeController.java',[
    ['if(!(error.getMostSpecificCause()', 'StageTrace.sqlError(error.getMostSpecificCause());if(!(error.getMostSpecificCause()']
  ])
  writeFileSync(dir+'/trace.sha256',hash.digest('hex')+'\n')
  return {context,sha:base.sha}
}
