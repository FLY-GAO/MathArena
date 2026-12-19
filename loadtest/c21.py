"""C2.1 同序号、同轮次配对。每次从原始样本生成报表，禁止带 -O 运行。"""
import csv
from pathlib import Path
import re
from statistics import median
import subprocess
import sys

if not __debug__:
    raise SystemExit("run without -O")
here=Path(__file__).resolve().parent
root=here/'results'/'phase-c21'
groups=sys.argv[1:] or ['dcopy8','dshort9','dwide10','dwide11','dshort12','dmixed13','dmixed14']
pairs={}
for test in groups:
    match=re.fullmatch('d(copy|short|wide|mixed)([0-9]{1,3})',test)
    assert match,test
    ref='dref'+match[2]
    assert ref not in pairs
    pairs[ref]=test
    for label in [ref,test]:
        info=(root/label/'env.txt').read_text().splitlines()
        assert info[0]=='a67143f45186d2a7aaf7a58beb3eb29bc16209bd96b42c789ede1c6413cf6d96'
        assert info[1]==('pool=16' if label.startswith(('dwide','dmixed')) else 'pool=12')
        environment=info[2:4]+sorted(line.split()[0] for line in info if line.startswith('sha256:') and '[matharena-perf-' not in line)+info[11:]
        if label==ref:base=environment
        else:assert base==environment
        digests=(root/label/'3-all.tsv').read_text().splitlines()
        skip=[s for s in digests if s.startswith('UPDATE `outbox_event` `o` JOIN')]
        assert bool(skip)==label.startswith('dmixed'),label
    same=(root/test/'trace.sha256').read_bytes()==(root/ref/'trace.sha256').read_bytes()
    assert same==(match[1] in ('copy','wide'))
labels=[key for pair in pairs.items() for key in pair]
for script in ['report','diagnose','segments','settlement']:
    subprocess.run([sys.executable,here/(script+'.py'),'--phase-c21',*labels],check=True)

def read(file):
    with (root/(file+'.csv')).open() as stream:return list(csv.DictReader(stream))
def write(file,rows):
    with (root/(file+'.csv')).open('w',newline='') as stream:
        writer=csv.DictWriter(stream,fieldnames=rows[0])
        writer.writeheader()
        writer.writerows(rows)
data={(label,str(run)):{} for label in labels for run in (1,2,3)}
def sample(row):
    return data[row.get('label',row.get('version')),row['run']]
for r in read('metrics'):
    assert not int(r['errors'])
    for k in ['p50','p95','p99','rate']:
        sample(r)[r['op']+'_'+k]=float(r[k])
for r in read('segments'):
    if r['role']!='finish' or r['stat'] not in ('mean','p95'):continue
    assert int(r['n'])==256
    for k in ['pre_pool','tx_pool','pool','auth_hold','tx_hold','push_hold','push_pool','commit','room_sql','check','aggregate','advance','business_tail','tx_work']:
        sample(r)[k+'_'+r['stat']]=float(r[k])
    if r['stat']=='mean':
        sample(r)['member_reads']=int(256*float(r['member_reads']))
        sample(r)['commit_share_pct']=round(100*float(r['commit'])/float(r['tx_hold']),4)
        sample(r)['tx_hold_share_pct']=round(100*float(r['tx_hold'])/sum(float(r[k]) for k in ['auth_hold','tx_hold','push_hold']),4)
for r in read('slowest'):
    if r['role']=='finish':sample(r)['tail_pool_pct']=float(r['pool_pct'])
for r in read('diagnostics'):
    if r['op']=='finish':
        for k in ['waiting','busy','acquisitions','gc_ms']:sample(r)[k]=int(r[k])
for r in read('settlement'):
    if r['group']=='duel':
        sample(r)['drain_ms']=float(r['after_last_close'])
        for k in ['write_p95','consume_p95','oldest_ms','rate']:
            sample(r)['duel_'+k]=float(r[k])
    else:
        for k in ['claim_mean','write_mean','consume_mean','after_last_close','peak_unsent']:
            sample(r)['practice_'+k]=float(r[k])
# 用同一条事件的结束时间和耗时还原开始时刻，绝不拿不同样本的 P95 直接做差。
practice={key:[] for key in data}
for r in read('events'):
    if r['group']=='practice':
        sent=int(r['write_end'])-float(r['write'])-float(r['confirm'])
        consumed=int(r['consume_end'])-float(r['consume'])
        practice[r['label'],r['run']].append((float(r['start']),sent,consumed))
for key,events in practice.items():
    assert len(events)==160
    out=data[key]
    out['practice_creation_ms']=max(e[0] for e in events)-min(e[0] for e in events)
    for k,i,j in [('to_send',1,0),('to_consumer',2,0),('send_to_consumer',2,1)]:
        out['practice_'+k+'_p95']=round(sorted(e[i]-e[j] for e in events)[151],4)
    timeline=sorted(e[1] for e in events)
    out['practice_send_gap_max']=round(max(y-x for x,y in zip(timeline,timeline[1:])),4)
limits={r['label']:int(r['pool']) for r in read('resources')}
for (label,run),row in data.items():
    assert {'finish_p95','pool_mean','tail_pool_pct','drain_ms','waiting'}<=row.keys()
    assert row['busy']<=limits[label]==(16 if label.startswith(('dwide','dmixed')) else 12)
    assert row.keys()==next(iter(data.values())).keys()
write('rounds',[dict(label=label,run=run,**row) for (label,run),row in data.items()])
out=[]
for variant in dict.fromkeys(re.sub('[0-9]+','',test) for test in groups):
    keys=[(a,b,str(run)) for a,b in pairs.items() if b.startswith(variant) for run in (1,2,3)]
    for metric in next(iter(data.values())):
        a=[data[ref,i][metric] for ref,test,i in keys]
        b=[data[test,i][metric] for ref,test,i in keys]
        ma,mb=median(a),median(b)
        change=round(100*(mb/ma-1),2) if ma else ''
        lower=sum(x>y for x,y in zip(a,b))
        # 每次同时移除同序号同轮的一对，再重新比较中位数。用于识别对单轮极端值的依赖。
        omitted=[]
        for i in range(len(a)):
            left=median(a[:i]+a[i+1:])
            if left:omitted.append(100*(median(b[:i]+b[i+1:])/left-1))
        out.append(dict(test=variant,metric=metric,base=round(ma,4),candidate=round(mb,4),
                        delta_pct=change,lower_pairs=lower,pairs=len(a),
                        omit_one_min_pct=round(min(omitted),2) if len(omitted)==len(a) else '',
                        omit_one_max_pct=round(max(omitted),2) if len(omitted)==len(a) else ''))
        if metric in ['finish_p95','finish_p99','pool_mean','tx_hold_mean','commit_mean','duelMQ_p95','progress_p95']:
            print(variant,metric,round(ma,2),round(mb,2),change,lower,len(a))
write('comparison',out)
