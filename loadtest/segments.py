"""阶段 C 诊断。关联客户端和服务端样本，保留独立维度，不相加不同请求的分位数。"""
from pathlib import Path
import csv, gzip, json, math, re, statistics, sys
from collections import defaultdict

c23=sys.argv[1:2]==['--phase-c23']
c22=c23 or sys.argv[1:2]==['--phase-c22']
c21=c22 or sys.argv[1:2]==['--phase-c21']
if c21:assert len(sys.argv)>2
c2=c21 or sys.argv[1:2]==['--phase-c2']
root=Path(__file__).resolve().parent/'results'/('phase-c23' if c23 else 'phase-c22' if c22 else 'phase-c21' if c21 else 'phase-c2' if c2 else 'phase-c')
labels=(sys.argv[2:] or 'dbase2 ddelay2 dpump2 dsolo2 dbase3 dskip3 dbase5 dskip5 dbase6 ddrain6 dbase7 ddrain7'.split()) if c2 else (sys.argv[1:] or 'cplain1 ctrace1 cgroup2 coffset2 cplain3 cfocus3'.split())
def percentile(values,p=.95):
    return sorted(values)[math.ceil(len(values)*p)-1]
def avg(values):
    return statistics.mean(values)
def write(name,rows):
    if not rows:return
    with (root/name).open('w',newline='',encoding='utf8') as f:
        writer=csv.DictWriter(f,fieldnames=list(rows[0]))
        writer.writeheader()
        for row in rows:writer.writerow({k:round(v,4) if isinstance(v,float) else v for k,v in row.items()})
def parse(r):
    kind,epoch,tag,calls,wait,pre,held,queue,*marks=r
    assert kind=='SPAN',kind
    m=dict(epoch=int(epoch),tag=tag,calls=int(calls),pool=int(wait)/1000,pre=int(pre)/1000,
           held=int(held),queue=int(queue)/1000)
    send=None
    confirms=[]
    for part in marks:
        key,value=part.split('=')
        if key.startswith('active'):m['active']=int(key[6:])
        elif key=='send':send=int(value)
        elif key=='confirm':
            assert send is not None
            confirms.append((int(value)/1000,(int(value)-send)/1000))
            send=None
        else:m[key]=int(value)/1000
    m['confirms']=confirms
    return m

reports=[];windows=[];joined=[];tails=[]
for label in labels:
    assert re.fullmatch('d(std|ack|pack|smart)[0-9]{1,3}' if c23 else 'd(std|ack|pack)[0-9]{1,3}' if c22 else 'd(ref|copy|short|wide|mixed)[0-9]{1,3}' if c21 else r'd(base|delay|pump|solo|skip|drain)[0-9]{1,3}' if c2 else 'c(smoke|plain|trace|focus|group|offset)[0-9]{1,3}',label)
    folder=root/label
    smoke=label.startswith('csmoke')
    plain=label.startswith('cplain')
    focus=c2 or label.startswith('cfocus')
    n=8 if smoke else 256
    spans=[parse(r) for r in csv.reader((folder/'spans.csv').open())]
    http={s['tag']:s for s in spans if s['tag'][0].isdigit()}
    pushes={s['tag'][5:]:s for s in spans if s['tag'].startswith('push-')}
    rounds=1 if smoke else 3
    assert len(http)==sum(s['tag'][0].isdigit() for s in spans)==(0 if plain else n*(1 if focus else 6)*rounds)
    for run in range(1,rounds+1):
        with gzip.open(folder/f'{run}-arena.jsonl.gz','rt') as f:arena=[json.loads(x) for x in f]
        terms={x['step']:x for x in arena if x['op']=='terminal'}
        assert len(terms)==n
        rows=defaultdict(list)
        for x in arena:
            if x['op'] not in ('finish','answer','replay'):continue
            assert x['ok']
            tag=x['step']
            role=x.get('role',x['op'])
            if x['op']=='finish':
                assert role in ('first','last') and terms[tag]['role']==role
            if plain or (focus and x['op']!='finish'):continue
            s=http[tag]
            if x['op']=='finish':assert ('last' in s)==(role=='last')
            pushed=pushes.get(tag)
            assert (pushed is None)==(role=='replay'),tag
            assert s['calls']==2 and s['pool']>=s['pre'],tag
            # 两次获取分别发生在进入 Commands 之前和开启命令事务时。
            # 只把前后差计入剩余耗时，事务内的 SQL/提交与框架时间互不重复。
            lookup=s['lookup']
            room=s.get('room',lookup)
            check=s.get('check',room)
            member=s.get('member',check)
            agg=s.get('aggregate',member)
            advance=s.get('advance',agg)
            biz=s.get('business',advance)
            rec=s.get('receipt',biz)
            parts=dict(outside=x['ms']-s['end'],pre_pool=s['pre'],prepare=s['command']-s['pre'],
                       tx_pool=s['pool']-s['pre'],open_tx=s['tx']-s['command']-(s['pool']-s['pre']),
                       account_sql=s['account']-s['tx'],lookup=lookup-s['account'],room_sql=room-lookup,
                       check=check-room,member=member-check,aggregate=agg-member,advance=advance-agg,
                       business_tail=biz-advance,receipt=rec-biz,before=s['before']-rec,
                       commit=s['commit']-s['before'],after=s['end']-s['commit'])
            assert abs(sum(parts.values())-x['ms'])<1e-5
            row=dict(label=label,run=run,role=role,tag=tag,ms=x['ms'],**parts,
                     server=s['end'],pool=s['pool'],tx=s['commit']-s['tx'],active=s['active'],
                     push_queue=pushed['queue'] if pushed else 0,push_ms=pushed['end'] if pushed else 0,
                     push_pool=pushed['pool'] if pushed else 0,terminal=terms[tag]['ms'] if tag in terms else 0)
            if c21:
                assert s['borrow1']<=s['release1']<=s['command']<=s['borrow2']<=s['tx']<=s['commit']<=s['release2']<=s['end']
                assert pushed['calls']==1 and pushed['borrow1']<=pushed['release1']<=pushed['end']
                assert ('aggregate' in s)==(role=='last' or not label.startswith('dshort')),tag
                row.update(auth_hold=s['release1']-s['borrow1'],tx_hold=s['release2']-s['borrow2'],
                           push_hold=pushed['release1']-pushed['borrow1'],tx_work=s['before']-s['tx'],
                           member_reads=int('aggregate' in s))
            rows[role].append(row);joined.append(row)
            if role in ('first','last'):rows['finish'].append(row)
        for role,g in rows.items():
            expected=n*4 if role=='answer' else n//2 if role in ('first','last') else n
            assert len(g)==expected,(label,run,role,len(g),expected)
            tail=sorted(g,key=lambda r:-r['ms'])[:math.ceil(.05*len(g))]
            base=dict(label=label,run=run,role=role)
            for stat,fn in [('p50',lambda a:percentile(a,.5)),('p95',percentile),('p99',lambda a:percentile(a,.99)),('mean',avg)]:
                reports.append(dict(**base,stat=stat,n=len(g),**{k:fn([r[k] for r in g]) for k in list(g[0])[4:]}))
            total=sum(r['ms'] for r in tail)
            tails.append(dict(**base,n=len(tail),last=sum(r['role']=='last' for r in tail),
                pool_pct=100*sum(r['pool'] for r in tail)/total,
                room_sql_pct=100*sum(r['room_sql'] for r in tail)/total,
                commit_pct=100*sum(r['commit'] for r in tail)/total,
                **{k:avg([r[k] for r in tail]) for k in list(g[0])[4:]}))
        if smoke:continue
        locks=[(float(a),t,int(count)) for a,t,count in csv.reader((folder/f'{run}-locks.tsv').open(),delimiter='\t')]
        assert locks
        for op in ('answer','finish','settlement'):
            batch=[x for x in arena if x['op']==('finish' if op=='settlement' else op)]
            a=min(x['began'] for x in batch)
            b=max(x['t'] for x in batch)
            if op=='settlement':
                with (folder/f'{run}-events.tsv').open() as f:
                    b=max(float(r['done']) for r in csv.DictReader(f,delimiter='\t') if r['event_type']=='DUEL_FINISHED')
            sample=[(t,l,v) for t,l,v in locks if a<=t<=b]
            assert sample,(label,op,run)
            drivers=[x for x in arena if x['op']=='driver' and a<=x['t']<=b+1000]
            bg=[s for s in spans if a<=s['epoch']<=b]
            # 每条确认按其自身返回时刻落窗，不用整次 dispatch 的开始时刻代替。
            confirms=[ms for s in spans for t,ms in s['confirms'] if a<=s['epoch']+t<=b]
            row=dict(label=label,run=run,op=op,window_ms=b-a,lock_samples=len(set(t for t,_,_ in sample)),
                     room_wait_edges_max=max([v for _,l,v in sample if l=='duel_room'] or [0]),
                     other_wait_edges_max=max([v for _,l,v in sample if l!='duel_room'] or [0]),
                     driver_cpu_peak=max(x['cpu'] for x in drivers),driver_mib=max(x['rss'] for x in drivers)/2**20,
                     loop_max=max(x['loopMax'] for x in drivers),confirms=len(confirms),confirm_p95=percentile(confirms) if confirms else '')
            if plain or focus:row['confirms']=''
            for cat in ('dispatch','consume','push','http'):
                group=[s for s in bg if (s['tag'][0].isdigit() if cat=='http' else s['tag'].startswith(cat))]
                for metric in ('calls','pool','held'):
                    available=not plain and (not focus or (cat in ('push','http') and op!='answer'))
                    row[cat+'_'+metric]=sum(r[metric] for r in group) if available else ''
            windows.append(row)
        print(label,run,'OK')
write('segments.csv',reports)
write('slowest.csv',tails)
write('windows.csv',windows)
write('joined.csv',joined)
if c22:sys.exit(0)  # 分档比较由 c22.py 负责
for label in labels:
    for role in ('first','last','finish','answer'):
        g=[r for r in tails if r['label']==label and r['role']==role]
        if g:print(label,role,'tail means',*(k+'='+str(round(statistics.median(r[k] for r in g),2))
              for k in ('ms','outside','pre_pool','tx_pool','room_sql','advance','commit','tx','push_queue')))
