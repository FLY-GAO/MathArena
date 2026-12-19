"""将同一事件的发布、消费、落库和积压采样连接起来。时间单位 ms。"""
from pathlib import Path
from collections import defaultdict
import csv, math, statistics, sys, re
c23=sys.argv[1:2]==['--phase-c23']
c22=c23 or sys.argv[1:2]==['--phase-c22']
c21=c22 or sys.argv[1:2]==['--phase-c21']
if c21:assert len(sys.argv)>2
root=Path(__file__).resolve().parent/'results'/('phase-c23' if c23 else 'phase-c22' if c22 else 'phase-c21' if c21 else 'phase-c2')
labels=(sys.argv[2:] if c21 else sys.argv[1:]) or 'dbase2 ddelay2 dpump2 dsolo2 dbase3 dskip3 dbase5 dskip5 dbase6 ddrain6 dbase7 ddrain7'.split()
rows=[];detail=[]

def save(name,values):
    with (root/name).open('w',newline='',encoding='utf8') as f:
        out=csv.DictWriter(f,fieldnames=values[0])
        out.writeheader()
        for row in values:
            out.writerow({k:round(v,4) if isinstance(v,float) else v for k,v in row.items()})

def p95(seq):
    return sorted(seq)[math.ceil(.95*len(seq))-1]

for label in labels:
    assert re.fullmatch('d(std|ack|pack|smart)[0-9]{1,3}' if c23 else 'd(std|ack|pack)[0-9]{1,3}' if c22 else 'd(ref|copy|short|wide|mixed)[0-9]{1,3}' if c21 else 'd(base|delay|pump|solo|skip|drain)[0-9]{1,3}',label)
    d=root/label
    mode=(d/'mode.txt').read_text().strip()
    assert mode==re.sub('[0-9]','',label[1:])+' consumers='+('1' if label.startswith('dsolo') else '2')
    pub={};con={};back=[];gate=defaultdict(list)
    for kind,*r in csv.reader((d/'settlement.csv').open()):
        if kind=='BACK':back.append(list(map(int,r)))
        elif kind=='GATE':gate[r[1]].append(int(r[0]))
        elif kind in ('PUB','CON'):
            index=pub if kind=='PUB' else con
            assert r[0] not in index,('duplicate',label,kind,r[0])
            index[r[0]]=list(map(int,r[1:]))
        else:raise ValueError(kind)
    assert len(pub)==864 and pub.keys()==con.keys(),(label,len(pub),len(con))
    seen=set()
    for run in (1,2,3):
        with (d/f'{run}-events.tsv').open() as f:
            events=list(csv.DictReader(f,delimiter='\t'))
        assert len(events)==288*run
        for group,kind,count in [('practice','PRACTICE_FINISHED',160),('duel','DUEL_FINISHED',128)]:
            samples=[]
            for r in events:
                id=r['attempt_id']
                if id in seen or r['event_type']!=kind:continue
                seen.add(id)
                assert r['state']=='DONE' and (r['sends'],r['failures'])==('1','0')
                start=float(r['closed'] if group=='duel' else r['created'])
                end=float(r['done'])
                sent,claim,confirm,update,changed=pub[id]
                finished,tx=con[id]
                data=dict(label=label,run=run,group=group,attempt=id,start=start,done=end,ms=end-start,
                          claim=claim/1e6,confirm=confirm/1e6,write=update/1e6,changed=changed,
                          consume=tx/1e6,write_end=sent,consume_end=finished)
                samples.append(data);detail.append(data)
            assert len(samples)==count,(label,run,group,len(samples))
            first=min(x['start'] for x in samples)
            last=max(x['start'] for x in samples)
            drained=max(x['consume_end'] for x in samples)
            snapshot=[x for x in back if first<=x[0]<=drained]
            assert snapshot and any(x[5]>=0 for x in snapshot),(label,run,group,'no queue samples')
            released=''
            if label.startswith('ddelay'):
                released=gate[group][run-1]
                assert last<=released<=min(x['done'] for x in samples),(label,group,run,released,last)
            row=dict(label=label,run=run,group=group,n=count,
                rate=count*1000/(drained-first),to_last_commit=drained-first,
                after_last_close=drained-last,after_release=drained-released if released else '',
                write_no_change=sum(x['changed']==0 for x in samples),
                sample_count=len(snapshot),missing_unacked=sum(x[5]<0 for x in snapshot),
                peak_outstanding=max(x[1] for x in snapshot),oldest_ms=max(x[2] for x in snapshot),
                peak_unsent=max(x[3] for x in snapshot),peak_ready=max(x[4] for x in snapshot),
                peak_unacked=max(x[5] for x in snapshot))
            for k in ['claim','confirm','write','consume','ms']:
                seq=[x[k] for x in samples]
                row[k+'_mean']=statistics.mean(seq)
                row[k+'_p95']=p95(seq)
            rows.append(row)
    assert seen==pub.keys()
    if c22:continue  # 同一项目可有三种到达率
    for g in ['practice','duel']:
        group=[r for r in rows if r['label']==label and r['group']==g]
        print(label,g,*(k+'='+str(round(statistics.median(r[k] for r in group),2)) for k in
          ['ms_p95','claim_p95','confirm_p95','write_p95','write_no_change','consume_p95','after_last_close','peak_unacked']))
save('settlement.csv',rows)
save('events.csv',detail)
