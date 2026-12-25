import io,random,unicodedata,re,tarfile,urllib.request,os
import numpy as np,soundfile as sf,soxr,pyarrow.parquet as pq
from huggingface_hub import hf_hub_download as get
def wav(b):
    a,r=sf.read(io.BytesIO(b),dtype='float32')
    if a.ndim>1:a=a.mean(1)
    return a if r==16000 else soxr.resample(a,r,16000)
def fleurs(l,n):
    f=get('google/fleurs',f'parquet-data/{l}/test-00000-of-00001.parquet',repo_type='dataset')
    t=pq.read_table(f,columns=['audio','raw_transcription','transcription']).to_pylist()
    seen=set();o=[]
    random.Random(1).shuffle(t)
    for x in t:
        if x['transcription'] in seen: continue
        seen.add(x['transcription']); o.append((wav(x['audio']['bytes']),x['raw_transcription']))
        if len(o)==n:break
    return o
def svq(l,env,n):
    f=get('google/mseb_svq',f'1.0.0/audio/utts_{l}_{env}.parquet',repo_type='dataset')
    pf=pq.ParquetFile(f); names=pf.schema_arrow.names
    t=pq.read_table(f).to_pylist(); random.Random(1).shuffle(t)
    if env=='clean': print('svq',l,names,len(t),{k:(v if not isinstance(v,(bytes,dict,list)) else type(v)) for k,v in t[0].items()})
    o=[];seen=set()
    for x in t:
        w=x['waveform']; 
        if x['text'] in seen: continue
        seen.add(x['text'])
        if isinstance(w,dict) and w.get('bytes'): a=wav(w['bytes'])
        else:
            a=np.array(w['array'] if isinstance(w,dict) else w,dtype='float32'); 
            if a.size and abs(a).max()>2:a=a/32768
        o.append((a,x['text']))
        if len(o)==n:break
    return o
def nptel(n):
    u='https://github.com/AI4Bharat/NPTEL2020-Indian-English-Speech-Dataset/releases/download/v0.1/nptel-pure-set.tar.gz'
    if not os.path.isdir('np'):
        urllib.request.urlretrieve(u,'np.tgz'); tarfile.open('np.tgz').extractall('np',filter='data')
    w=[];
    for d,_,fs in os.walk('np'):
        for f in fs:
            if f.endswith('.wav'):w.append(os.path.join(d,f))
    w.sort(); random.Random(1).shuffle(w); o=[]
    for f in w:
        t=None
        for c in(f.replace('.wav','.txt').replace('/wav/',s) for s in('/corrected_txt/','/original_txt/','/txt/')):
            if os.path.exists(c): t=open(c).read().strip();break
        if t is None: continue
        o.append((wav(open(f,'rb').read()),t))
        if len(o)==n:break
    return o
def sets(want=None):
    A={'ta_read':fleurs('ta_in',150),'ta_ask':svq('ta_in','clean',150),'ta_ask_noisy':svq('ta_in','background_speech',40)+svq('ta_in','traffic_noise',40)+svq('ta_in','media_noise',40),
            'en_ask':svq('en_in','clean',150),'en_ask_noisy':svq('en_in','background_speech',40)+svq('en_in','traffic_noise',40)+svq('en_in','media_noise',40),'en_lecture':[] if want else nptel(100)}
    return {k:v for k,v in A.items() if not want or k in want}
def norm(t):
    t=unicodedata.normalize('NFC',t).lower().replace('\u200c','').replace('\u200d','')
    t=''.join(' ' if unicodedata.category(c)[0] in 'PSZC' and c!="'" else c for c in t)
    return re.sub(r'\s+',' ',t).strip()

def yodas():
    """Tamil YouTube videos (YODAS2, CC-BY): people talking as they do, with English words."""
    from huggingface_hub import HfApi
    import json
    a=HfApi(); 
    try:
        f=[(x.path,getattr(x,'size',0)) for x in a.list_repo_tree('espnet/yodas2','data/ta000',repo_type='dataset',recursive=True)]
        print('yodas',len(f),f[:6])
        ts=[p for p,_ in f if p.endswith('.json') and 'text' in p]; au=[(p,s) for p,s in f if p.endswith('.tar.gz')]
        T=json.load(open(get('espnet/yodas2',ts[0],repo_type='dataset')))
        T={v['audio_id']:v['text'] for v in T}
        name=ts[0].split('/')[-1].split('.')[0]; p=[x for x in au if name in x[0]][0]; print(p,len(T))
        g=tarfile.open(get('espnet/yodas2',p[0],repo_type='dataset')); o=[]; per={}
        c=0
        for m in g:
            c+=1
            if c<4: print(m.name)
            if not m.name.endswith('.wav'): continue
            i=m.name.split('/')[-1][:-4]
            if i not in T: continue
            with g.extractfile(m) as q: b=q.read()
            x,r=sf.read(io.BytesIO(b),dtype='float32'); n=0
            for k,t in T[i].items():
                e=re.search(r'-(\d+)-(\d+)$',k); s0,s1=int(e[1])/100,int(e[2])/100
                ta=sum('\u0b80'<=c<='\u0bff' for c in t); la=sum(c.isascii() and c.isalpha() for c in t)
                if 3<s1-s0<12 and ta>10 and n<3: o.append((soxr.resample(x[int(s0*r):int(s1*r)],r,16000) if r!=16000 else x[int(s0*r):int(s1*r)],t)); n+=1
            if len(o)>=80: break
        print('yt clips',len(o),list(T)[:2],list(T[list(T)[0]].items())[:2]); return {'yt':o} if o else {}
    except Exception as e:
        import traceback; traceback.print_exc(); return {}
