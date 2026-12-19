"""按固定到达率、同序号和同轮配对。只读取本阶段新建隔离项目。"""
import csv, gzip, json, math, re, subprocess, sys
from collections import defaultdict
from pathlib import Path
from statistics import mean, median

if not __debug__:raise SystemExit('run without -O')
here=Path(__file__).resolve().parent
c23=sys.argv[1:2]==['--phase-c23']
phase='phase-c23' if c23 else 'phase-c22'
root=here/'results'/phase
if c23:
    tests=sys.argv[2:] or ['std-smart53','std-smart60','pack-smart58','pack-smart59','ack-pack57','std-smart56']
else:
    tests=sys.argv[1:] or ['dack16','dack17','dpack18','dpack19','dpack20']
assert tests
plans={}
pairs={}
traces={'dack':'8b424b3b9da9ec950e8490d0f4365e8ed300897310294dc5d6abb84726d03464',
        'dsmart':'c037ad45c34b88a610a49cd79d677e6dbebad11c5d949f6d642604fcffb661d2',
        'dpack':'5a9a69c239cb04b7a7329f5d7c9e7a1a252a0219f6ea831431d42f0f2df640d9',
        'dstd':'5dbd8446ed52b08a254e63bb7e78352c8c28e68766c5d466ffd1450131aca934'}
for test in tests:
    if c23:
        match=re.fullmatch('(std|ack|pack)-(pack|smart)([0-9]{1,3})',test)
        assert match and match[1]!=match[2],test
        ref,test=('d'+name+match[3] for name in match.groups()[:2])
    else:
        match=re.fullmatch('d(ack|pack)([0-9]{1,3})',test)
        assert match,test
        ref='dstd'+match[2]
    assert ref not in pairs
    pairs[ref]=test
    for label in (ref,test):
        if c23:
            plans[label]=(root/label/'plan.txt').read_text().strip()
            assert plans[label] in ['mixed 40,40,40','serial 20,40,160'] and plans[label]==plans[ref]
        assert (root/label/'trace.sha256').read_text().strip()==traces[label.rstrip('0123456789')],label
        info=(root/label/'env.txt').read_text().splitlines()
        assert info[:2]==['a67143f45186d2a7aaf7a58beb3eb29bc16209bd96b42c789ede1c6413cf6d96','pool=12']
        env=info[2:4]+sorted(l.split()[0] for l in info if l.startswith('sha256:') and '[matharena-perf-' not in l)+info[11:]
        if label==ref:baseline=env
        else:assert env==baseline
        assert not (root/label/'warnings.txt').read_text(encoding='utf8').strip(),label
labels=[k for pair in pairs.items() for k in pair]
assert len(set(labels))==len(labels)
for script in ['report','diagnose','segments','settlement']:
    subprocess.run([sys.executable,here/(script+'.py'),'--'+phase,*labels],check=True)

def read(file):
    with (root/(file+'.csv')).open() as f:return list(csv.DictReader(f))
def write(file,rows):
    with (root/(file+'.csv')).open('w',newline='') as f:
        out=csv.DictWriter(f,fieldnames=rows[0])
        out.writeheader()
        for r in rows:out.writerow({k:round(v,4) if isinstance(v,float) else v for k,v in r.items()})
def p95(a):return sorted(a)[math.ceil(len(a)*.95)-1]

def sql_snapshot(file,empty=False):
    # Performance Schema 是自启动以来累计值。只取两个快照都存在的摘要，不能将缺失项当成 0。
    result={'ack':[0,0,0]} if empty else {}
    with file.open() as f:
        for digest,*fields in csv.reader(f,delimiter='\t'):
            if digest=='Variable_name':break
            if digest=='COMMIT':name='commit'
            elif digest.startswith('UPDATE `outbox_event`') and 'TIMESTAMPADD' in digest:name='ack'
            else:continue
            count,total,lock,examined,errors=map(int,fields)
            assert not errors and name not in result
            result[name]=[count,total,lock]
    assert len(result)==2,file
    return result

def db_window(label,i,row):
    base=root/label
    mixed=c23 and plans[label].startswith('mixed')
    before=sql_snapshot(base/(i+'-sql.tsv'),mixed and i=='1')
    after=sql_snapshot(base/(i+'-all.tsv'))
    for name in ('commit','ack'):
        count,total,lock=[end-start for start,end in zip(before[name],after[name])]
        assert count>0 and total>=0 and lock>=0
        if name=='ack':assert count==(288 if mixed else 128)
        row['db_'+name+'_calls']=count
        row['db_'+name+'_mean']=total/count
        row['db_'+name+'_lock_mean']=lock/count
    with (base/(i+'-locks.tsv')).open() as f:
        samples=defaultdict(int)
        for epoch,table,waiting in csv.reader(f,delimiter='\t'):
            samples[epoch]+=int(waiting) if table=='outbox_event' else 0
    row['db_lock_samples']=len(samples)
    row['db_outbox_wait_samples']=sum(v>0 for v in samples.values())
    row['db_outbox_wait_peak']=max(samples.values())

runs={(l,str(i)):{} for l in labels for i in (1,2,3)}
def key(r):return r['label'],r['run']
for r in read('metrics'):
    assert int(r['errors'])==0
    for k in ('p50','p95','p99','rate'):runs[key(r)][r['op']+'_'+k]=float(r[k])
for r in read('segments'):
    if r['role']=='finish' and r['stat']=='mean':
        for k in ('pool','tx_hold','commit'):runs[key(r)]['finish_'+k+'_mean']=float(r[k])
for r in read('settlement'):
    g=r['group']
    for k in ('peak_outstanding','peak_unsent','peak_ready','peak_unacked','oldest_ms','after_last_close','rate','claim_mean','write_mean','confirm_mean','consume_mean'):
        runs[key(r)][g+'_'+k]=float(r[k])
spans={}
reservations=defaultdict(list)
allocated=defaultdict(list)
permits=defaultdict(list)
for label in labels:
    with (root/label/'spans.csv').open() as f:
        for seq,(typ,ts,tag,calls,wait,pre,held,queue,*marks) in enumerate(csv.reader(f)):
            assert typ=='SPAN'
            if c23 and tag=='admit':
                assert label.startswith('dsmart') and int(calls)==0
                v={re.sub('[0-9]+$','',k):int(re.search('[0-9]+$',k)[0]) for k,val in
                   (part.split('=') for part in marks) if k!='end'}
                assert v['limit'] in (1,2) and 0<=v['pause']<=5 and (not v['left'] or v['limit']==1)
                permits[label].append(dict(ts=int(ts),**v))
            if tag not in ('claim','settle','write'):continue
            ids=[x.split('=')[0][3:] for x in marks if x.startswith('evt')]
            if not ids:
                assert tag=='claim'
                continue
            m={k:int(v)/1000 for k,v in (part.split('=') for part in marks)}
            assert int(calls)==1 and m['borrow1']<=m['release1']<=m['end']
            s={'epoch':int(ts),'pool':int(wait)/1000,'hold':m['release1']-m['borrow1']}
            if tag!='write':
                assert m['borrow1']<=m['tx']<=m['before']<=m['commit']<=m['release1']
                s.update(work=m['before']-m['tx'],commit=m['commit']-m['before'])
            if tag=='claim':
                assert len(ids)<= (2 if label.startswith(('dpack','dsmart')) else 1)
                s.update(seq=seq,size=len(ids))
            for position,id in enumerate(ids,1):
                k=label,id,tag
                if c23 and tag=='claim':
                    history=reservations[label,id]
                    if history:
                        # 未发的第二条可被释放并重新领取。只允许早于唯一回写的同类预领。
                        prev=history[-1]
                        assert prev['position']==2 and (label,id,'write') not in spans
                        assert 0<s['epoch']-prev['epoch']<20000
                    history.append(dict(s,position=position))
                    spans[k]=s
                    continue
                assert k not in spans,k
                spans[k]=s
events=defaultdict(list)
details=[]
for r in read('events'):
    g=r['group']
    d=dict(label=r['label'],run=r['run'],group=g,attempt=r['attempt'])
    for tag in ('claim','write','settle'):
        s=spans.pop((r['label'],r['attempt'],tag))
        for k,v in s.items():d[tag+'_'+k]=v
    start=float(r['start'])
    if c23:
        history=reservations.pop((r['label'],r['attempt']))
        assert d['claim_epoch']<=d['write_epoch']
        d.update(event_start=start,commit_return=float(r['consume_end']),reservations=len(history))
        for j,item in enumerate(history,1):
            allocated[key(r),g].append(dict(label=r['label'],run=r['run'],group=g,attempt=r['attempt'],
                reservation=j,final=int(j==len(history)),**{'claim_'+k:v for k,v in item.items()}))
    sent=float(r['write_end'])-float(r['write'])-float(r['confirm'])
    consumed=float(r['consume_end'])-float(r['consume'])
    d.update(to_claim=d['claim_epoch']-start,to_send=sent-start,send_to_consumer=consumed-sent,
             to_return=float(r['consume_end'])-start,done=float(r['ms']))
    details.append(d)
    events[key(r),g].append(d)
assert not spans and not reservations
if c23:write('reservations',[r for batch in allocated.values() for r in batch])
write('transactions',details)
for (label,i),row in runs.items():
    with gzip.open(root/label/(i+'-http.jsonl.gz'),'rt') as f:samples=sorted([json.loads(x) for x in f],key=lambda x:x['i'])
    assert len(samples)==160 and [r['i'] for r in samples]==list(range(160))
    assert {str(r['id']) for r in samples}=={r['attempt'] for r in events[(label,i),'practice']}
    rate=samples[0]['rate']
    assert rate in (20,40,80,160)
    assert all(r['ok'] and r['status']==200 and r['rate']==rate and r['target']==samples[0]['target']+1000*r['i']/rate for r in samples)
    drift=[abs(r['began']-r['target']) for r in samples]
    span=max(r['began'] for r in samples)-min(r['began'] for r in samples)
    row.update(target=rate,actual=159000/span,drift_p95=p95(drift),drift_max=max(drift))
    assert row['drift_p95']<=50 and abs(row['actual']/rate-1)<=.05,(label,i,'arrival drift',row['drift_p95'],row['actual'])
    db_window(label,i,row)
    if c23:
        from c23_window import window
        window(root,label,i,plans[label],row,samples,permits[label],events[(label,i),'practice']+events[(label,i),'duel'],
               allocated[(label,i),'practice']+allocated[(label,i),'duel'])
    for g in ('practice','duel'):
        batch=events[(label,i),g]
        assert len(batch)==(160 if g=='practice' else 128)
        # 两条事件可能共用一次领取提交。先按同一项目中的 SPAN 行号去重，再按事件数摊销。
        leases=allocated[(label,i),g] if c23 else batch
        claims={r['claim_seq']:r for r in leases}
        if not c23:assert sum(r['claim_size'] for r in claims.values())==len(batch)
        if label.startswith('dpack') and g=='duel':assert len(claims)<len(batch)
        row[g+'_claim_transactions']=len(claims)
        row[g+'_claim_commit_per_event']=sum(r['claim_commit'] for r in claims.values())/len(batch)
        row[g+'_claim_hold_per_event']=sum(r['claim_hold'] for r in claims.values())/len(batch)
        if c23:
            # 同批可横跨两类事件。给每条分配 1/size 的事务份额，合计时不重复计数。
            row[g+'_claim_transactions']=sum(1/r['claim_size'] for r in leases)
            for col in ('commit','hold'):
                row[g+'_claim_'+col+'_per_event']=sum(r['claim_'+col]/r['claim_size'] for r in leases)/len(batch)
        for metric in ('to_claim','to_send','send_to_consumer','to_return','claim_pool','claim_work','claim_commit','claim_hold','write_pool','write_hold','settle_pool','settle_work','settle_commit','settle_hold'):
            values=[r[metric] for r in (claims.values() if metric.startswith('claim_') else batch)]
            row[g+'_'+metric+'_p95']=p95(values)
            row[g+'_'+metric+'_mean']=mean(values)
    if not c23:assert row.keys()==next(iter(runs.values())).keys()
columns=dict.fromkeys(k for row in runs.values() for k in row)
write('rounds',[dict(label=l,run=i,**{k:data.get(k,'') for k in columns})for (l,i),data in runs.items()])
groups=defaultdict(list)
for ref,test in pairs.items():
    for i in ('1','2','3'):
        a,b=runs[ref,i],runs[test,i]
        assert a['target']==b['target']
        name=(plans[ref].split()[0]+'-'+ref.rstrip('0123456789')[1:]+'-'+test.rstrip('0123456789')[1:]) if c23 else re.sub('[0-9]+','',test)
        groups[name,a['target']].append((a,b))
comparison=[]
for (variant,rate),paired in groups.items():
    assert all(x.keys()==y.keys()==paired[0][0].keys() for x,y in paired)
    for metric in paired[0][0]:
        a,b=zip(*[(x[metric],y[metric]) for x,y in paired])
        ma,mb=median(a),median(b)
        lower=sum(x>y for x,y in zip(a,b))
        delta=round(100*(mb/ma-1),2) if ma else ''
        comparison.append(dict(test=variant,rate=rate,metric=metric,base=ma,candidate=mb,delta_pct=delta,lower_pairs=lower,pairs=len(a)))
        if metric in ('practiceMQ_p95','practice_after_last_close','duelMQ_p95','finish_p95','close_p95','practice_claim_commit_mean','practice_write_hold_mean'):
            print(variant,rate,metric,round(ma,2),round(mb,2),delta,lower,len(a))
write('comparison',comparison)
if c23:
    # 记录分位数回退及逐对方向，不使用单轮梯度替代六对主测。
    guard=[]
    for r in comparison:
        if not re.fullmatch('(close|answer|progress|match|ready|wsAuth|reconnect|finish|finish_last|terminal_last|duelMQ|practiceMQ)_p(95|99)',r['metric']):continue
        g=groups[r['test'],r['rate']]
        k=r['metric']
        guard.append(dict(**r,above_5pct_pairs=sum(y[k]>1.05*x[k] for x,y in g),
            above_5pct_median=int(r['candidate']>1.05*r['base']),
            min_base=min(x[k] for x,y in g),max_base=max(x[k] for x,y in g),
            min_candidate=min(y[k] for x,y in g),max_candidate=max(y[k] for x,y in g)))
    write('guardrails',guard)
