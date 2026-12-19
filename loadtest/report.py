"""只从逐样本数据和数据库快照计算指标。任何缺样、错误、阶段重叠均显式列出。"""
import csv, gzip, json, math, re, statistics, sys
from collections import defaultdict
from pathlib import Path

root = Path(__file__).resolve().parent / 'results'
labels = sys.argv[1:] or ['before1', 'after', 'after256']
c23=sys.argv[1:2]==['--phase-c23']
c22=c23 or sys.argv[1:2]==['--phase-c22']
c21=c22 or sys.argv[1:2]==['--phase-c21']
if c21:assert len(sys.argv)>2
c2=c21 or labels[0]=='--phase-c2'
c=c2 or labels[0]=='--phase-c'
deep = c or labels[0]=='--deep'
if c2:
    root /= 'phase-c23' if c23 else 'phase-c22' if c22 else 'phase-c21' if c21 else 'phase-c2'
    labels=labels[1:] or 'dbase2 ddelay2 dpump2 dsolo2 dbase3 dskip3 dbase5 dskip5 dbase6 ddrain6 dbase7 ddrain7'.split()
elif c:
    root /= 'phase-c'
    labels=labels[1:] or 'cplain1 ctrace1 cgroup2 coffset2 cplain3 cfocus3'.split()
elif deep:
    root /= 'phase-b'
    labels = labels[1:] or ['bcontrol2','bfinal2']
experiments=deep and labels[0]=='--experiments'
if experiments:
    labels=labels[1:] or ['bbase','bsql','bpool','bfinal','bcontrol']
prefix='experiments-' if experiments else ''
rows, issues, resources = [], [], []

def check(ok, reason):
    if not ok:
        issues.append([label, run, reason])

def read(p):
    with gzip.open(p, 'rt', encoding='utf8') as f:
        return [json.loads(x) for x in f if x.strip()]

targets={}
def summary(op, n, group):
    if c22 and op=='close':targets[label,run]=group[0]['rate']
    times = sorted(x['ms'] for x in group if x['ok'])
    t0, t1 = min(x['began'] for x in group), max(x['t'] for x in group)
    errors = len(group) - len(times)
    percentiles = [times[math.ceil(p*len(times))-1] if times else None for p in (.5,.95,.99)]
    rows.append(dict(label=label,run=run,op=op,n=n,samples=len(group),errors=errors,
                     error_pct=100*errors/len(group),start=t0,end=t1,span_ms=t1-t0,
                     rate=len(group)*1000/(t1-t0),p50=percentiles[0],p95=percentiles[1],p99=percentiles[2]))
    check(not errors, f'{op}/{n} errors {errors}')
    return t0,t1

for label in labels:
    assert re.fullmatch(r'd(std|ack|pack|smart)[0-9]{1,3}' if c23 else 'd(std|ack|pack)[0-9]{1,3}' if c22 else r'd(ref|copy|short|wide|mixed)[0-9]{1,3}' if c21 else r'd(base|delay|pump|solo|skip|drain)[0-9]{1,3}' if c2 else r'c(plain|trace|focus|group|offset)[0-9]{1,3}' if c else r'b(base|sql|pool|final|control)[0-9]{0,3}' if deep else r'(before|after)[a-z0-9]{0,10}',label)
    folder = root / label
    probe = [list(map(int,r[1:])) for r in csv.reader((folder/'probe.csv').open()) if r]
    peaks = defaultdict(list)
    for line in (folder/'containers.csv').read_text().splitlines():
        m=re.search(r'-(app|mysql|redis|web|rabbit)-1,([.0-9]+)%,([.0-9]+)([KkMG]iB)',line)
        if m:
            factor={'kib':1/1024,'mib':1,'gib':1024}[m[4].lower()]
            peaks[m[1]].append((float(m[2]),float(m[3])*factor))
    resource={'label':label,'samples':len(probe),'heapMiB':round(max(r[2] for r in probe)/2**20,2)}
    for i,key in enumerate(('busy','waiting','pool','brokerReady','outstanding','L1hits','L1miss','L2hits'),3):
        resource[key]=max(r[i] for r in probe)
    for name in ('app','mysql','redis','rabbit','web'):
        for idx,key in enumerate(('CPU_pct','MiB')):
            resource[name+'_'+key]=round(max(x[idx] for x in peaks[name]),2)
    resources.append(resource)
    extended=label.startswith('after256')
    for run in range(1,2 if extended else 4):
        def path(file):
            return folder / f'{run}-{file}'
        groups = defaultdict(list)
        for x in ([] if extended else read(path('http.jsonl.gz'))):
            if 'began' in x:
                groups[x['op'],x['n']].append(x)
        end = 0
        for n in (() if extended else (40,) if deep else (4,16,40)):
            for op in (('close',) if c22 else ('paper','close') if c2 else ('login','hot','rank','paper','close')):
                batch = groups[op,n]
                count=({'hot':200,'rank':200,'login':10}.get(op,4) if deep else 100 if op in ('hot','rank') else 4)
                check(len(batch)==n*count,f'{op}/{n} missing')
                if not batch: continue
                first,last=summary(op,n,batch)
                if op!='close':
                    check(first>=end,f'{op}/{n} overlap {end-first:.1f}ms')
                end=max(end,last)
        arena=read(path('arena.jsonl.gz'))
        for x in arena:
            if 'began' in x: groups[x['op'],x['n']].append(x)
        if c:
            for op in ('finish','terminal'):
                for role in ('first','last'):
                    batch=[r for r in groups[op,256] if r.get('role')==role]
                    check(len(batch)==128,f'{op}/{role} count')
                    if batch: summary(op+'_'+role,256,batch)
            check(bool([x for x in arena if x['op']=='driver']),'driver telemetry')
            check(path('locks.tsv').stat().st_size>0,'lock samples')
            if label.startswith(('cgroup','coffset')):
                prev=0
                for wave in (1,2):
                    terminal=[x for x in groups['terminal',256] if x.get('batch')==wave]
                    steps={x['step'] for x in terminal}
                    arrivals=[x for x in groups['finish',256] if x['step'] in steps]
                    check(len(arrivals)==128 and len(steps)==128,'batch size')
                    check(sum(x['role']=='first' for x in terminal)==(64 if label.startswith('cgroup') else 128*(2-wave)),'batch mix')
                    if arrivals:
                        a,b=summary('batch'+str(wave),128,arrivals)
                        check(a>prev,'batch overlap')
                        prev=b
            checks=next(csv.DictReader(path('checks.tsv').open(),delimiter='\t'))
            counts={'members':256,'answer_receipts':1024,'finish_receipts':416}
            for k,v in checks.items():check(int(v)==counts.get(k,0)*run,f'{k}={v}')
        large=extended or deep
        check([r['live'] for r in arena if r['op']=='online']==([256] if large else [8,40,136]),'online')
        check([r['rooms'] for r in arena if r['op']=='wave']==([128] if large else [4,16,48]),'rooms')
        check(arena[-1].get('live')==(256 if large else 136) and arena[-1]['op']=='end','WS end')
        check(not any(x['op']=='disconnect' for x in arena),'disconnect')
        if large:
            batch=groups['reconnect',256]
            check(len(batch)==8,'reconnect')
            summary('reconnect',256,batch)
            check(arena[-1]['t']-next(x['t'] for x in arena if x['op']=='wave')>=(2999 if deep else 59999),'hold time')
        for n in ([256] if large else [8,32,96]):
            for op in ('wsAuth','ticket','match','ready','answer','progress','replay','finish','heartbeat'):
                batch=groups[op,n]
                if op!='heartbeat':
                    extra=8 if large and op=='wsAuth' else 0
                    check(len(batch)==n*(4 if op in ('answer','progress') else 1)+extra,f'{op}/{n} missing')
                if batch: summary(op,n,batch)
            check(len({x['i'] for x in groups['answer',n] if x['ok']})==n,f'active/{n}')
        events=list(csv.DictReader(path('events.tsv').open(),delimiter='\t'))
        specs=[('PRACTICE_FINISHED','practiceMQ',[4,16,40],4),('DUEL_FINISHED','duelMQ',[8,32,96],.5)]
        if deep: specs=[('PRACTICE_FINISHED','practiceMQ',[40],4),('DUEL_FINISHED','duelMQ',[256],.5)]
        for event,op,sizes,k in ([('DUEL_FINISHED','duelMQ',[256],.5)] if extended else specs):
            batch=sorted((e for e in events if e['event_type']==event),key=lambda e:int(e['attempt_id']))
            m=int(sum(sizes)*k)
            check(len(batch)==m*run,event+' count')
            at=m*(run-1)
            for n in sizes:
                count=int(n*k)
                samples=[]
                for e in batch[at:at+count]:
                    start=float(e['closed' if op=='duelMQ' else 'created'])
                    ok=e['state']=='DONE'
                    done=float(e['done']) if ok else start
                    samples.append(dict(t=done,began=start,ok=ok,ms=done-start))
                if samples: summary(op,n,samples)
                at+=count
        audit=path('audit.tsv').read_text().splitlines()
        actual={}
        for keys,values in zip(audit[::2],audit[1::2]):
            actual.update(zip(keys.split(),map(int,values.split())))
        expected=dict(accounts=176,checkins=40,sessions=416,papers=240,tickets=136,matched=136,
            rooms=68,started=68,finished=68,players=136,answers=544,ratings=136,events=308,
            done=308,sends=308,consumed=308,reviews=136,facts=680,correct=544,missed=136)
        if large:
            expected=dict(accounts=256,sessions=256,tickets=256,matched=256,rooms=128,started=128,
                finished=128,players=256,answers=1024,ratings=256,events=128,done=128,sends=128,
                consumed=128,reviews=256,facts=1280,correct=1024,missed=256)
            if deep:
                expected.update(accounts=296,sessions=296 if c2 else 696,checkins=40,papers=160,events=288,done=288,sends=288,consumed=288)
        if c22:expected.update(accounts=416,sessions=416,checkins=160)
        for key in set(actual)|set(expected):
            check(actual.get(key)==expected.get(key,0)*run,f'{key}={actual.get(key)}')
        if extended and (folder/'recovery.txt').exists():
            recovery=[line.split() for line in (folder/'recovery.txt').read_text().splitlines()[1:]]
            check(len(set(r[1] for r in recovery))==1,'ranking hash')
            check([list(map(int,r[2:6])) for r in recovery]==[[128,128,128,0],[144,128,128,0],[144,144,144,0]],'recovery')
if not rows: sys.exit('no samples')
with (root/(prefix+'resources.csv')).open('w',newline='') as f:
    w=csv.DictWriter(f,fieldnames=list(resources[0]))
    w.writeheader()
    w.writerows(resources)
with (root/(prefix+'metrics.csv')).open('w',newline='') as f:
    w=csv.DictWriter(f,fieldnames=list(rows[0]))
    w.writeheader()
    for r in rows: w.writerow({k:round(v,4) if isinstance(v,float) else v for k,v in r.items()})
table=['# 各并发档实测结果','',
       '各项分别取轮间中位数，P95 范围列出各轮最小值和最大值。延迟单位为毫秒，速率按每秒计。样本与失败为各轮之和。详见[统计口径](../../docs/11-performance.md)。','',
       '| 操作 | 负载 | 版本 | 轮数 | 样本 | 失败 | 速率 | P50 | P95 | P99 | P95 范围 |',
       '|---|---:|---|---:|---:|---:|---:|---:|---:|---:|---:|']
if deep:
    table[2]=table[2].replace('../../docs/11-performance.md','../../../docs/12-performance-b.md')
if c:
    table[2]=table[2].replace('12-performance-b.md','14-performance-c.md')
    if c22:
        table[2]=table[2].replace('14-performance-c.md','17-performance-c22.md')+' 版本后 @ 数字是本轮练习目标交卷次数/秒。40 为调度 VU 数，对战始终为 256 人。'
        if c23:table[2]=table[2].replace('17-performance-c22.md','18-performance-c23.md')
    elif c21:
        table[2]=table[2].replace('14-performance-c.md','16-performance-c21.md')+' 同号对照，copy 为同版本重复。'
    elif c2:
        table[2]=table[2].replace('14-performance-c.md','15-performance-c2.md')+' 同号对照，delay 仅用于诊断。'
    else:
        table[2]+=' 同号配对。plain 与 trace / focus 比较观测方式，group 与 offset 比较交卷时序。各组业务代码相同。'
if not (Path(__file__).resolve().parents[1] / 'docs').is_dir():
    # 公开仓库只包含首页，保留各场景说明并移除本地报告链接。
    table[2]=re.sub(r'详见\[统计口径\]\([^)]+\)。','',table[2])
def target(r):return targets.get((r['label'],r['run']))
for op,n,t in dict.fromkeys((r['op'],r['n'],target(r)) for r in rows):
    print(f'{op:12} {n:3} @{t}' if c22 else f'{op:12} {n:3}',end='')
    for label in labels:
        g=[r for r in rows if r['label']==label and r['op']==op and r['n']==n and target(r)==t]
        if g:
            values=[statistics.median(r[key] for r in g) for key in ['rate','p50','p95','p99']]
            print(' |',*(f'{v:7.2f}' for v in values),end='')
            p=[r['p95'] for r in g]
            counts=[sum(r[k] for r in g) for k in ['samples','errors']]
            fields=[op,n,f'{label}@{t}' if c22 else label,len(g),*counts,*(f'{v:.2f}' for v in values),f'{min(p):.2f}–{max(p):.2f}']
            table.append('| '+' | '.join(map(str,fields))+' |')
    print()
print('issues',issues)
if issues:
    table.extend(['','## 未通过的检查','']+['- '+' / '.join(map(str,item)) for item in issues])
(root/(prefix+'summary.md')).write_text('\n'.join(table)+'\n',encoding='utf8')
if issues: sys.exit(1)
if c:
    # 只比较同一序号的交替对照。用原始分位数计算，显示时才舍入。
    comparisons=[]
    for test in labels:
        if c23 and labels.index(test)%2==0:continue
        mode=re.fullmatch('d(ack|pack|smart)([0-9]+)' if c23 else 'd(ack|pack)([0-9]+)' if c22 else 'd(copy|short|wide|mixed)([0-9]+)' if c21 else 'd(delay|pump|solo|skip|drain)([0-9]+)' if c2 else 'c(trace|focus|offset)([0-9]+)',test)
        if not mode:continue
        control=('dstd' if c22 else 'dref' if c21 else 'dbase' if c2 else 'cgroup' if mode[1]=='offset' else 'cplain')+mode[2]
        if c23:control=labels[labels.index(test)-1]
        if control not in labels:continue
        for op in dict.fromkeys(r['op'] for r in rows if r['label']==test):
            def series(label):
                return [r['p95'] for r in rows if r['label']==label and r['op']==op]
            a,b=series(control),series(test)
            assert len(a)==len(b)==3
            if c22:
                for i,(x,y) in enumerate(zip(a,b),1):
                    assert targets[control,i]==targets[test,i]
                    comparisons.append(dict(control=control,test=test,run=i,target=targets[test,i],op=op,
                        base_p95=round(x,2),test_p95=round(y,2),delta_pct=round(100*(y/x-1),2) if x else ''))
                continue
            ma,mb=statistics.median(a),statistics.median(b)
            comparisons.append(dict(control=control,test=test,op=op,base_p95=round(ma,2),test_p95=round(mb,2),
                delta_pct=round(100*(mb/ma-1),2) if ma else '',faster_pairs=sum(y<x for x,y in zip(a,b)),
                **{f'base_{i+1}':round(x,2) for i,x in enumerate(a)},
                **{f'test_{i+1}':round(x,2) for i,x in enumerate(b)}))
    if comparisons:
        with (root/'pairs.csv').open('w',newline='') as f:
            w=csv.DictWriter(f,fieldnames=list(comparisons[0]))
            w.writeheader()
            w.writerows(comparisons)
