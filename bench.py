import sys,time,resource,json,sherpa_onnx as so,jiwer,urllib.request,tarfile,os
from data import *
m=sys.argv[1]; T=2
R='https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/'
def rel(n):
    urllib.request.urlretrieve(R+n+'.tar.bz2','x.tbz'); tarfile.open('x.tbz').extractall('.',filter='data'); return n+'/'
rss=lambda:resource.getrusage(resource.RUSAGE_SELF).ru_maxrss//1024
def make(m):
    if m[:3]=='sra':
        r='SumanthBolle/SraVaani-1.5-sherpa-onnx-int8'; p=[get(r,f,revision='871128932345eabad1e0510a98e61f3cc154f896') for f in('encoder.int8.onnx','decoder.int8.onnx','joiner.int8.onnx','tokens.txt')]
        return so.OfflineRecognizer.from_transducer(*p,num_threads=T,model_type='nemo_transducer',feature_dim=128,blank_penalty=float(m.split('-')[1]) if '-' in m else 0,decoding_method='modified_beam_search' if 'beam' in m else 'greedy_search')
    if m=='indic':
        b='https://github.com/vimora-studio/voice-models/releases/download/sherpa-onnx-indicconformer-ta-ctc-int8/'
        import glob
        for i in range(3): urllib.request.urlretrieve(f'https://raw.githubusercontent.com/bspblueprint/naal_launcher/main/app/model/tamil.onnx.{i}',f't{i}')
        open('ta.onnx','wb').write(b''.join(open(f't{i}','rb').read() for i in range(3)))
        urllib.request.urlretrieve('https://raw.githubusercontent.com/bspblueprint/naal_launcher/main/app/src/main/assets/tamil/tokens.txt','ta.txt')
        return so.OfflineRecognizer.from_nemo_ctc('ta.onnx','ta.txt',num_threads=T)
    if m=='omni':
        d=rel('sherpa-onnx-omnilingual-asr-1600-languages-300M-ctc-v2-int8-2026-02-05'); return so.OfflineRecognizer.from_omnilingual_asr_ctc(d+'model.int8.onnx',d+'tokens.txt',num_threads=T)
    if m=='wsmall':
        d=rel('sherpa-onnx-whisper-small'); return so.OfflineRecognizer.from_whisper(d+'small-encoder.int8.onnx',d+'small-decoder.int8.onnx',d+'small-tokens.txt',language='ta',num_threads=T)
    if m=='parakeet':
        d=rel('sherpa-onnx-nemo-parakeet_tdt_transducer_110m-en-36000-int8'); return so.OfflineRecognizer.from_transducer(d+'encoder.int8.onnx',d+'decoder.int8.onnx',d+'joiner.int8.onnx',d+'tokens.txt',num_threads=T,model_type='nemo_transducer')
S=sets(['ta_ask','ta_ask_noisy','en_ask','ta_read']); S.update(yodas()); print({k:(len(v),round(sum(len(a) for a,_ in v)/16000/len(v),1)) for k,v in S.items()})
if m=='lid':
    for n in('tiny','base'):
        d=rel(f'sherpa-onnx-whisper-{n}')
        l=so.SpokenLanguageIdentification(so.SpokenLanguageIdentificationConfig(whisper=so.SpokenLanguageIdentificationWhisperConfig(encoder=d+f'{n}-encoder.int8.onnx',decoder=d+f'{n}-decoder.int8.onnx'),num_threads=T))
        for k,v in S.items():
            from collections import Counter
            c=Counter();t=0
            for a,_ in v:
                s=l.create_stream();s.accept_waveform(16000,a);t0=time.time();c[l.compute(s)]+=1;t+=time.time()-t0
            print('LID',n,k,dict(c.most_common(8)),'%.2f s each'%(t/len(v)))
    sys.exit()
b=rss();t0=time.time();rec=make(m);load=time.time()-t0
def hear(a):
    s=rec.create_stream();s.accept_waveform(16000,a);rec.decode_stream(s);return s.result.text.strip()
ta=lambda s:sum('\u0b80'<=c<='\u0bff' for c in s); la=lambda s:sum(c.isascii() and c.isalpha() for c in s)
hear(S['ta_ask'][0][0])
for k,v in S.items():
    if m=='wsmall': v=v[:40]
    H=[];t=0;dur=0
    for a,r in v:
        t0=time.time();h=hear(a);t+=time.time()-t0;dur+=len(a)/16000;H.append((norm(r),norm(h),h,r))
    p=[(r,h) for r,h,_,_ in H if r]
    say=sum(ta(h)>la(h) for _,h,_,_ in H)
    other=sum(any(ord(c)>=0x900 and ord(c)<0xe00 and not 0xb80<=ord(c)<=0xbff for c in h) for _,h,_,_ in H)
    print('RESULT %s %-13s WER %.1f CER %.1f  work/s %.3f  tamil-script %d of %d, other Indian script %d, empty %d'%(m,k,100*jiwer.wer([r for r,_ in p],[h or '-' for _,h in p]),100*jiwer.cer([r for r,_ in p],[h or '-' for _,h in p]),t/dur,say,len(v),other,sum(not h for _,h,_,_ in H)))
    o=jiwer.process_words([r for r,_ in p],[h or '-' for _,h in p]); print('   deleted %d inserted %d changed %d of %d'%(o.deletions,o.insertions,o.substitutions,o.hits+o.substitutions+o.deletions))
    num=[(r,h) for _,_,h,r in H if re.search(r'\d',r)]; print('   with a number:',len(num))
    for r,h in num[:12]: print('  NREF',r,'\n  NHYP',h)
    if k=='yt':
        for _,_,h,r in H[:60]: print('  REF',r,'\n  HYP',h)
print('MEM',m,b,'->',rss(),'MB; load %.1f s'%load)
