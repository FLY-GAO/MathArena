"""验证阶段 C 的 8 人分支与开场冒烟，拒绝把功能用例计入容量。"""
import csv, gzip, json, re, sys
from pathlib import Path

root=Path(__file__).resolve().parent/'results/phase-c'
for label in sys.argv[1:] or ['csmoke1','cpaths1']:
    assert re.fullmatch('c(smoke|paths)[0-9]{1,3}',label)
    base=root/label
    smoke=label.startswith('csmoke')
    runs=1 if smoke else 3
    spans=list(csv.reader((base/'spans.csv').open()))
    assert all(row[0]=='SPAN' for row in spans)
    http={row[2]:dict(x.split('=') for x in row[8:]) for row in spans if row[2][0].isdigit()}
    expiry=[row for row in spans if row[2]=='expiry' and any(s.startswith('closed=') for s in row)]
    assert len(expiry)==(0 if smoke else runs*2)
    for i in range(1,runs+1):
        with gzip.open(base/f'{i}-arena.jsonl.gz') as f:
            samples=[json.loads(x) for x in f]
        assert all(x.get('ok',True) for x in samples) and samples[-1]['op']=='end' and samples[-1]['live']==8
        def count(op):return sum(x['op']==op for x in samples)
        assert count('answer')==32 and count('replay')==8 and count('reconnect')==8
        for x in samples:
            if 'step' not in x or x['op']=='terminal':continue
            marks=http[x['step']]
            assert 'commit' in marks
            if x['op']=='auto':assert 'closed' in marks
            if x['op'] in ('finishReplay','replay'):assert 'room' not in marks and 'receipt' not in marks
        audit=(base/f'{i}-audit.tsv').read_text().splitlines()
        actual={k:int(v) for names,values in zip(audit[::2],audit[1::2]) for k,v in zip(names.split(),values.split(),strict=True)}
        if smoke:
            checks=next(csv.DictReader((base/'1-checks.tsv').open(),delimiter='\t'))
            assert all(int(v)=={'members':8,'answer_receipts':32,'finish_receipts':12}.get(k,0) for k,v in checks.items())
            expected=dict(accounts=10,checkins=2,sessions=14,papers=4,tickets=8,matched=8,rooms=4,started=4,
                finished=4,players=8,answers=32,ratings=8,events=8,done=8,sends=8,consumed=8,reviews=8,facts=40,correct=32,missed=8)
            assert count('finish')==8 and count('terminal')==8
            with gzip.open(base/'1-http.jsonl.gz') as f:
                h=[json.loads(x) for x in f]
            assert len([x for x in h if 'began' in x])==20 and all(x['ok'] for x in h)
        else:
            expected=dict(members=8,winners=2,losers=2,draws=4,events=4,done=4,consumed=4,
                          valid=34,answers=34,missed=6,reviews=6,answer_receipts=34,finish_receipts=2)
            assert count('auto')==count('finishReplay')==count('finish')==2
            for kind in ('auto','timeout'):
                assert sum(x.get('kind')==kind for x in samples)==4
        for k in actual.keys()|expected.keys():
            assert actual.get(k)==expected.get(k,0)*i,(label,i,k,actual.get(k))
        print(label,i,'OK',actual['done'],'DONE')
