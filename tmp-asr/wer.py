import re,glob,os
S=[l.strip() for l in open('t/sent.txt')]
R={l.split(' ',1)[0]:l.split(' ',1)[1].strip().lower() for l in open('sherpa-onnx-whisper-base.en/test_wavs/trans.txt')}
R={'real0.wav':R['0.wav'],'real1.wav':R['1.wav']}
def n(s):
    s=s.lower().replace('what\'s','what is').replace('i 2 c','i2c').replace('i two c','i2c').replace('i-2-c','i2c').replace('i²c','i2c').replace('you tube','youtube').replace("doesn't","does not").replace("didn't","did not").replace("can't","cannot").replace("can not","cannot").replace('bootloader','boot loader').replace('l.e.d','led').replace('g.p.i.o','gpio')
    return re.sub(r"[^a-z0-9' ]"," ",s).split()
def ed(a,b):
    p=list(range(len(b)+1))
    for i,x in enumerate(a,1):
        q=[i]
        for j,y in enumerate(b,1): q.append(min(p[j]+1,q[-1]+1,p[j-1]+(x!=y)))
        p=q
    return p[-1]
for f in sorted(glob.glob('r/*.txt')):
    g={'indian':[0,0],'us':[0,0],'real':[0,0]};A=W=0;af=[];fi=[]
    for l in open(f):
        w,d,k,a,fs,t=l.rstrip('\n').split('|',5)
        ref=R[w] if w in R else S[int(w[:2])]
        key='real' if w in R else ('us' if w.endswith('_16.wav') else 'indian')
        r=n(ref); g[key][0]+=ed(r,n(t)); g[key][1]+=len(r)
        A+=float(d);W+=float(k)
        if w not in R: af.append(float(a)); fi.append(float(fs))
    if A: print(f"{os.path.basename(f):16} work/s {W/A:.3f}  after-end {sum(af)/len(af):5.0f} ms  first text at {sum(fi)/len(fi):5.0f} ms  WER "+' '.join(f"{k} {100*e/max(1,m):.0f}%" for k,(e,m) in g.items()))
