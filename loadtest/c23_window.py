"""C2.3 前台请求、投递决策和真实领取事务的重叠检查。"""
from collections import Counter, defaultdict
import gzip, json, math

def latency(row,op,data):
    times=sorted(x['ms'] for x in data)
    row[op+'_count']=len(times)
    row[op+'_over_500ms']=sum(v>500 for v in times)
    for p in (50,95,99):
        row[op+'_p'+str(p)]=times[math.ceil(len(times)*p/100)-1]

def window(root,label,i,plan,row,samples,permits,events,leases):
    with gzip.open(root/label/(i+'-arena.jsonl.gz'),'rt') as f:
        game=[json.loads(line) for line in f]
    kind,rates=plan.split()
    assert int(rates.split(',')[int(i)-1])==row['target']
    a=min(r['began'] for r in samples)
    b=max(r['t'] for r in samples)
    c=max(r['began'] for r in samples)
    gates=[x['start'] for x in game if x['op']=='mixed']
    assert gates==([samples[0]['target']] if kind=='mixed' else [])
    claims=Counter(r['claim_seq'] for r in leases)
    assert len(events)==288 and all(claims[r['claim_seq']]==r['claim_size'] for r in leases)
    assert sum(r['final'] for r in leases)==288
    row['reclaimed']=len(leases)-288
    row['claims']=len(claims)
    row['double_claims']=sum(size==2 for size in claims.values())
    groups=defaultdict(set)
    for r in leases:groups[r['claim_seq']].add(r['group'])
    row['cross_claims']=sum(len(g)==2 for g in groups.values())
    row['total_claim_ms']=sum(r['claim_commit']/r['claim_size'] for r in leases)
    row['claim_ms_per_event']=row['total_claim_ms']/len(events)
    last=max(r['commit_return'] for r in events)
    row['joint_settle_rate']=288000/(last-min(r['event_start'] for r in events))
    row['joint_tail']=last-max(r['event_start'] for r in events)
    def decision_stats(start,end,op):
        choices=[p for p in permits if start<=p['ts']<=end]
        if label.startswith('dsmart') and op=='all':assert choices
        row[op+'_decisions']=len(choices)
        row[op+'_yielded']=sum(p['pause']>0 for p in choices)
        row[op+'_forced_single']=sum(p['left']>0 for p in choices)
        row[op+'_pair_allowed']=sum(p['limit']==2 for p in choices)
        row[op+'_claims']=len({r['claim_seq'] for r in leases if start<=r['claim_epoch']<=end})
        row[op+'_settles']=sum(start<=r['settle_epoch']<=end for r in events)
    decision_stats(a,last,'all')
    for op in ('close','answer','finish','progress'):
        batch=samples if op=='close' else [x for x in game if x['op']==op]
        row[op+'_over_500ms']=sum(x['ms']>500 for x in batch)
    for op in ('answer','finish'):
        actions=[x for x in game if x['op']==op]
        start=min(x['began'] for x in actions)
        end=max(x['t'] for x in actions)
        if kind=='mixed' and op=='answer':assert abs(start-gates[0])<=50
        row[op+'_start_offset']=start-a
        row[op+'_overlap_ms']=max(0,min(end,b)-max(start,a))
        row[op+'_practice_arrivals']=sum(start<=r['began']<=end for r in samples)
        if kind=='mixed':
            assert start<c and row[op+'_practice_arrivals']>0,(label,i,op,start-c)
            latency(row,'practice_during_'+op,[r for r in samples if start<=r['began']<=end])
        else:assert start>b
        decision_stats(start,end,op)

    # 摘要为项目内累计计数，检查实际执行的租约更新次数包含所有退回后再次领取。
    import csv
    def reserved(round_no):
        with (root/label/(str(round_no)+'-all.tsv')).open() as f:
            return next(int(x[1]) for x in csv.reader(f,delimiter='\t')
                        if x[0].startswith('UPDATE `outbox_event` SET `lease` = ? , `sends`'))
    assert reserved(i)-(reserved(int(i)-1) if i!='1' else 0)==len(leases),(label,i)
