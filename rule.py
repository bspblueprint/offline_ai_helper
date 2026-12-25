# The app's rule for the language (TwoTongues), on whole recordings that arrive 0.3 s at a time, with a pause at the end
import sys,numpy as np,sherpa_onnx as so
from collections import Counter
from data import *
k,part=sys.argv[1],int(sys.argv[2])
p=[get('SumanthBolle/SraVaani-1.5-sherpa-onnx-int8',f,revision='871128932345eabad1e0510a98e61f3cc154f896') for f in('encoder.int8.onnx','decoder.int8.onnx','joiner.int8.onnx','tokens.txt')]
rec=so.OfflineRecognizer.from_transducer(*p,num_threads=2,model_type='nemo_transducer',feature_dim=128,blank_penalty=2)
def t(a):
    s=rec.create_stream();s.accept_waveform(16000,a);rec.decode_stream(s);return s.result.text.strip()
def isT(x):
    a=sum('\u0b80'<=c<='\u0bff' for c in x); b=sum(c.isascii() and c.isalpha() for c in x); return a>0 and a*5>=a+b
R=16000;FIRST=R*6//5;SECOND=R*3;TAIL=R*4
class Both:
    def __init__(s): s.T=None; s.ch=0; s.looks=0
    def hear(s,a,pause):
        n=len(a)
        look=True if s.T else (pause or n>=s.ch+FIRST) if s.T is None else (pause and s.ch*4<n*3) or (s.ch<R*27//10 and n>=s.ch+R*9//10)
        if look:
            s.looks+=1; b=a[n-TAIL:] if s.T is False and n>TAIL else a
            x=t(b); s.ch=n
            if any(c.isalpha() for c in x): s.T=isT(x)
            if s.T: return 'ta'
        if s.T is None and not pause: return ''
        return 'en'
c=Counter(); flips=0; shown=0; n=0; looks=0; miss=[]
for i,(a,r) in enumerate(sets([k])[k]):
    if i%2!=part: continue
    v=np.nonzero(np.abs(a)>0.03)[0]
    a=a[max(0,v[0]-4800):v[-1]+4000] if len(v) else a
    b=Both(); seen=[]
    for e in range(4800,len(a),4800): seen.append(b.hear(a[:e],False))
    f=b.hear(a,True); c[f]+=1; n+=1; looks+=b.looks; other='en' if k[:2]=='ta' else 'ta'
    shown+=other in seen; flips+=.3*seen.count(other)
    if f!=k[:2]: miss.append((round(len(a)/R,1),r,t(a)))
print('RULE',k,part,n,dict(c),'other language shown on the way',shown,'for %.1f s on average'%(flips/max(1,shown)),'looks %.1f'%(looks/n))
for m in miss: print('  MISS',m)
