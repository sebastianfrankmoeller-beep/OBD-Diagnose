import json,re,sys
SRC=sys.argv[1] if len(sys.argv)>1 else '.'
OK={'7E0','740','752','745','743','744','711','742','74E','758','712','747','74D','750'}
PETROL=re.compile(r'throttle|knock|lpg|ethanol|petrol|spark|ignition advance|anti-pinking|wastegate|canister|richness|o2 |oxygen|lambda|phaser|dephas|camshaft phas|evaporat|vapor|alcohol|battery\.cells|traction battery|kwh|charging|e-tech|ev ',re.I)
def load(name):
    return json.load(open(f'{SRC}/{name}/signalsets/v3/default.json'))['commands']
def key(c): return c['hdr']+':'+json.dumps(c['cmd'],sort_keys=True)
def collect():
    out=[];seen=set()
    for c in load('renault-trafic'):
        if c['hdr'] in OK:
            out.append(('trafic',c)); seen.add(key(c))
    for c in load('renault'):
        if c['hdr'] not in OK or key(c) in seen: continue
        sigs=[s for s in c['signals'] if not PETROL.search(s['name']) and s.get('path')!='Battery.Cells']
        if not sigs: continue
        c=dict(c); c['signals']=sigs
        out.append(('renault',c)); seen.add(key(c))
    return out
if __name__=='__main__':
    cmds=collect()
    names=sorted({s['name'] for _,c in cmds for s in c['signals']})
    print(len(cmds),len(names),file=sys.stderr)
    for n in names: print(n)
