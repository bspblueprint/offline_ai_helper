import sys,time,json,re,sherpa_onnx as so,numpy as np,urllib.request,tarfile
from data import *
R='https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/'
def rss():
    d={l.split(':')[0]:l.split()[1] for l in open('/proc/self/status') if ':' in l and len(l.split())>1}
    return int(d['VmRSS'])//1024,int(d['RssAnon'])//1024,int(d['RssFile'])//1024
r='SumanthBolle/SraVaani-1.5-sherpa-onnx-int8'
p=[get(r,f,revision='871128932345eabad1e0510a98e61f3cc154f896') for f in('encoder.int8.onnx','decoder.int8.onnx','joiner.int8.onnx','tokens.txt')]
import os; print('SIZES',[(os.path.basename(x),os.path.getsize(x)) for x in p]); b=rss();t0=time.time()
rec=so.OfflineRecognizer.from_transducer(*p,num_threads=2,model_type='nemo_transducer',feature_dim=128,blank_penalty=2)
print('MEM before',b,'loaded',rss(),'in %.1f s'%(time.time()-t0))
def hear(a):
    s=rec.create_stream();s.accept_waveform(16000,np.asarray(a,dtype=np.float32));rec.decode_stream(s);return s.result.text.strip()
rng=np.random.default_rng(1)
for sec in (1,3,5,10):
    x=rng.normal(0,0.02,16000*sec); t0=time.time(); h=hear(x); print('NOISE',sec,'s ->',repr(h),'%.2f s'%(time.time()-t0),rss())
    print('SILENCE',sec,repr(hear(np.zeros(16000*sec))))
x=rng.normal(0,0.02,16000*25);hear(x);print('MEM after 25 s of sound',rss()); import ctypes; ctypes.CDLL('libc.so.6').malloc_trim(0); print('MEM trimmed',rss())
ta=lambda s:sum('\u0b80'<=c<='\u0bff' for c in s); la=lambda s:sum(c.isascii() and c.isalpha() for c in s)
if sys.argv[1]=='clip':
    import base64,wave
    S=sets(['ta_read']); n=0
    for a,t in sorted(S['ta_read'],key=lambda x:len(x[0])):
        h=hear(a); r=norm(t); g=norm(h)
        if r==g and len(a)>16000*3:
            w=io.BytesIO(); o=wave.open(w,'wb'); o.setnchannels(1); o.setsampwidth(2); o.setframerate(16000); o.writeframes((np.clip(a,-1,1)*32767).astype('<i2').tobytes()); o.close()
            print('CLIPTEXT',len(a)/16000,t); b=base64.b64encode(w.getvalue()).decode()
            for i in range(0,len(b),4000): print('CLIP%d'%n,b[i:i+4000])
            n+=1
            if n==2: break
    print('CLIPS',n)
elif sys.argv[1]=='share':
    S=sets(['ta_ask','ta_ask_noisy','ta_read','en_ask','en_lecture','en_ask_noisy']); print(list(S))
    for k,v in S.items():
        r=[]
        for a,_ in v:
            h=hear(a); r.append((ta(h)/max(1,ta(h)+la(h)),h))
        print('SHARE',k,len(r),'no letters',sum(not (ta(h)+la(h)) for _,h in r),'any Tamil',sum(x>0 for x,_ in r),*['>%.2f: %d'%(c,sum(x>c for x,_ in r)) for c in (.1,.25,.4,.5)])
        for x,h in [z for z in r if 0<z[0]<.6][:12]: print('  ','%.2f'%x,h)
elif sys.argv[1]=='detect':
    S=sets(['ta_ask','ta_ask_noisy','en_ask','en_lecture','en_ask_noisy'])
    for k,v in S.items():
        for cut in (1.0,1.5,2.0,3.0,99):
            c={'ta':0,'en':0,'none':0};t=0
            for a,_ in v:
                n=np.argmax(np.abs(a)>0.03) ; a=a[max(0,n-3200):]
                a=a[:int(16000*cut)]; t0=time.time(); h=hear(a); t+=time.time()-t0
                c['none' if ta(h)+la(h)==0 else 'ta' if ta(h)>la(h) else 'en']+=1
            print('DETECT',k,'first',cut,'s',c,'%.2f s each'%(t/len(v)))
else:
    from huggingface_hub import HfApi
    a=HfApi(); f=[(x.path,getattr(x,'size',0)) for x in a.list_repo_tree('espnet/yodas2','data/ta000',repo_type='dataset',recursive=True)]
    ts=[q for q,_ in f if q.endswith('.json') and 'text' in q]; au=[(q,s) for q,s in f if q.endswith('.tar.gz')]; print('yodas',len(f),ts[:3])
    for k0 in range(3):
        T=json.load(open(get('espnet/yodas2',ts[k0],repo_type='dataset'))); T={v['audio_id']:v['text'] for v in T}
        name=ts[k0].split('/')[-1].split('.')[0]; q=[x for x in au if name in x[0]][0]
        g=tarfile.open(get('espnet/yodas2',q[0],repo_type='dataset')); n=0; vids=0
        for m in g:
            i=m.name.split('/')[-1][:-4]
            if not m.name.endswith('.wav') or i not in T: continue
            with g.extractfile(m) as z: x,sr=sf.read(io.BytesIO(z.read()),dtype='float32')
            c=0
            for k,t in T[i].items():
                e=re.search(r'-(\d+)-(\d+)$',k); s0,s1=int(e[1])/100,int(e[2])/100
                if 3<s1-s0<12 and len(t)>15:
                    y=x[int(s0*sr):int(s1*sr)]; y=soxr.resample(y,sr,16000) if sr!=16000 else y
                    print('  CAP',t,'\n  HYP',hear(y)); c+=1
                    if c>=2: break
            vids+=c>0
            if vids>=18: break
