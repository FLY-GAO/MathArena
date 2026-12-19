"""按项目号、轮次配对。汇总两种测试顺序，不合并原始样本计算分位。"""
import csv, statistics, sys, re
from pathlib import Path

root=Path(__file__).resolve().parent/'results/phase-c2'
drain=sys.argv[1:2]==['--drain']
variant='ddrain' if drain else 'dskip'
prefix='drain-' if drain else ''
ids=(sys.argv[2:] or ['6','7']) if drain else (sys.argv[1:] or ['3','5'])
assert len(set(ids))==len(ids) and all(re.fullmatch('[0-9]{1,3}',i) for i in ids)
def read(file):
    with (root/file).open() as stream:return list(csv.DictReader(stream))
metrics=read('metrics.csv')
events=read('settlement.csv')
tail=read('slowest.csv')
samples={}
for i in ids:
    for label in ['dbase'+i,variant+i]:
        previous=[0,0,0]
        for run in (1,2,3):
            data={}
            for row in metrics:
                if row['label']==label and int(row['run'])==run:
                    assert int(row['errors'])==0
                    for stat in ['p50','p95','p99','rate']:
                        data[row['op']+'_'+stat]=float(row[stat])
            assert 'finish_p95' in data
            for group in ('duel','practice'):
                row,=[r for r in events if r['label']==label and r['group']==group and int(r['run'])==run]
                for key in ['write_p95','claim_p95','consume_p95','after_last_close','confirm_p95','oldest_ms','write_no_change','rate']:
                    data[group+'_'+key]=float(row[key])
            row,=[r for r in tail if r['label']==label and r['role']=='finish' and int(r['run'])==run]
            data['tail_pool_pct']=float(row['pool_pct'])
            lines=(root/label/f'{run}-all.tsv').read_text().splitlines()
            sql=[l for l in lines if l.startswith(('UPDATE `outbox_event` SET `state` = ? , `cause_code`','UPDATE `outbox_event` `o` JOIN'))]
            current=[sum(int(line.split('\t')[j]) for line in sql) for j in (1,2,3)]
            assert current[0]-previous[0]==288 and all(line.endswith('\t0') for line in sql)
            for j,k in enumerate(['write_count','write_sql_ms','write_lock_ms']):data[k]=current[j]-previous[j]
            previous=current
            samples[label,run]=data
def save(file,rows):
    with (root/file).open('w',newline='') as f:
        writer=csv.DictWriter(f,fieldnames=list(rows[0]))
        writer.writeheader()
        writer.writerows(rows)
save(prefix+'rounds.csv',[dict(label=l,run=r,**v) for (l,r),v in samples.items()])
comparison=[]
for metric in next(iter(samples.values())):
    def values(arm):return [samples[arm+i,j][metric] for i in ids for j in (1,2,3)]
    a,b=values('dbase'),values(variant)
    ma,mb=statistics.median(a),statistics.median(b)
    delta=round(100*(mb/ma-1),2) if ma else ''
    count=sum(x>y for x,y in zip(a,b))
    comparison.append(dict(metric=metric,base=round(ma,3),candidate=round(mb,3),delta_pct=delta,lower_pairs=count,pairs=len(a)))
    if metric.endswith('_p95') or metric in ['finish_p99','practiceMQ_p99','duelMQ_p99','write_lock_ms','write_sql_ms']:
        print(metric,round(ma,2),round(mb,2),delta,count)
save(prefix+'comparison.csv',comparison)
