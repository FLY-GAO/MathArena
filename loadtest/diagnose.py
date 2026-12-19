"""将 50 ms 采样与实际请求时间窗对齐。窗口可能重叠，不把总等待归于单个线程。"""
import csv, statistics, math, sys
from pathlib import Path
from bisect import bisect_right, bisect_left

root=Path(__file__).resolve().parent/'results'/('phase-c23' if '--phase-c23' in sys.argv else 'phase-c22' if '--phase-c22' in sys.argv else 'phase-c21' if '--phase-c21' in sys.argv else 'phase-c2' if '--phase-c2' in sys.argv else 'phase-c' if '--phase-c' in sys.argv else 'phase-b')
prefix='experiments-' if '--experiments' in sys.argv else ''
metrics=list(csv.DictReader((root/(prefix+'metrics.csv')).open()))
operations=['login','hot','rank','paper','ticket','ready','answer','finish','duelMQ']
if '--phase-c2' in sys.argv or '--phase-c21' in sys.argv or '--phase-c22' in sys.argv or '--phase-c23' in sys.argv:operations+=['close','practiceMQ']
out=[]
for label in dict.fromkeys(r['label'] for r in metrics):
    logs=list(csv.reader((root/label/'timing.csv').open()))
    pool=[list(map(int,r[1:])) for r in logs if r[0]=='POOL']
    times=[r[0] for r in pool]
    auth=[(int(t),op,int(ns)/1e6) for kind,t,op,ns,*_ in logs if kind=='LOGIN']
    assert times==sorted(times) and len(times)>100 and auth
    for m in metrics:
        if m['label']!=label or m['op'] not in operations:
            continue
        a,b=float(m['start']),float(m['end'])
        # 用界内样本计算峰值；累计计数按左右包围样本相减。
        i,j=bisect_left(times,a),bisect_right(times,b)
        assert 0<i<j<len(pool),(label,m)
        diff=[y-x for x,y in zip(pool[i-1],pool[j])]
        calls=diff[3]
        out.append(dict(version=label,run=m['run'],op=m['op'],sample_ms=diff[0],
            busy=max(r[1] for r in pool[i:j]),waiting=max(r[2] for r in pool[i:j]),
            acquisitions=calls,wait_ms=round(diff[4]/1e6,2),mean_wait_ms=round(diff[4]/1e6/calls,3),
            held_ms=diff[5],gc_ms=diff[6]))
        if m['op']=='login':
            for step in ('byLogin','matches','session'):
                samples=sorted(ms for t,op,ms in auth if op==step and a<=t<=b)
                assert len(samples)==int(m['samples']),(m,step,len(samples))
                for stat,val in [('mean',statistics.mean(samples)),('p95',samples[math.ceil(.95*len(samples))-1])]:
                    out[-1][step+'_'+stat]=round(val,3)

with (root/(prefix+'diagnostics.csv')).open('w',newline='') as f:
    writer=csv.DictWriter(f,fieldnames=list(out[0]))
    writer.writeheader()
    writer.writerows(out)
if '--phase-c22' in sys.argv or '--phase-c23' in sys.argv:sys.exit(0)  # 同一项目可有三种到达率，由 c22.py 分档输出
for label in dict.fromkeys(r['version'] for r in out):
    print(label)
    for op in operations:
        rows=[r for r in out if r['version']==label and r['op']==op]
        if not rows:continue
        keys=['waiting','acquisitions','mean_wait_ms','held_ms','gc_ms']
        if op=='login':keys+=list(rows[0])[11:]
        print(op,*(key+'='+str(statistics.median(r[key] for r in rows)) for key in keys))
