import json,urllib.request,sys,time
def post(port,path,d):
    r=urllib.request.Request(f'http://127.0.0.1:{port}{path}',json.dumps(d).encode(),{'Content-Type':'application/json'}); return json.load(urllib.request.urlopen(r,timeout=300))
load=lambda f:[l.rstrip('\n').split('\t') for l in open(f)]
IM=lambda s,shots,q:"<|startoftext|><|im_start|>system\n"+s+"<|im_end|>\n"+''.join(f"<|im_start|>user\n{a}<|im_end|>\n<|im_start|>assistant\n{b}<|im_end|>\n" for a,b in shots)+f"<|im_start|>user\n{q}<|im_end|>\n<|im_start|>assistant\n"
D="Reply with one word, SIMPLE or COMPLEX.\nSIMPLE: correct the grammar or spelling of a short sentence, or reword a short sentence.\nCOMPLEX: everything else: Linux, code, how or why questions, explanations, professional or formal writing."
F=[("Correct this: he go to school","SIMPLE"),("How do I check disk space in Linux?","COMPLEX"),("Fix the grammar: we was happy","SIMPLE"),("Make this professional: give me the file now","COMPLEX"),("Reword this: I am hungry","SIMPLE"),("Explain what a pointer is","COMPLEX"),("Is this correct: she have a car","SIMPLE"),("Write a formal mail about a delay","COMPLEX")]
F2=F+[("Correct my English: the server are down","SIMPLE"),("Teach me the past tense","COMPLEX"),("Another way to say I am sad","SIMPLE"),("Rephrase professionally: I am busy","COMPLEX"),("Fix this line: I has a doubt","SIMPLE"),("Why does my program crash?","COMPLEX")]
V={'desc only':(D,[],lambda q:q),'desc+8':(D,F,lambda q:q),'desc+14':(D,F2,lambda q:q),'short+14':("Label the request: SIMPLE or COMPLEX.",F2,lambda q:q),'wrapped+14':(D,[(f"Request: {a}\nLabel:",b) for a,b in F2],lambda q:f"Request: {q}\nLabel:")}
def label(t): t=t.strip().upper(); return 'S' if t.startswith('SIMPLE') else 'C' if t.startswith('COMPLEX') else '?'
for v,(s,sh,w) in V.items():
    for f in ('dev.tsv','test.tsv'):
        T=load(f); R=[]; t0=time.time()
        for k,q in T:
            r=post(8081,'/completion',{'prompt':IM(s,sh,w(q)),'n_predict':5,'temperature':0,'cache_prompt':True,'n_probs':0}); R.append((k,label(r['content']),q,r['content'],r['timings']))
        ok=sum(a==b for a,b,*_ in R); print(f"{v:12} {f}: {ok}/{len(T)}; simple right {sum(a==b=='S' for a,b,*_ in R)}/{sum(a=='S' for a,*_ in R)}, complex right {sum(a==b=='C' for a,b,*_ in R)}/{sum(a=='C' for a,*_ in R)}, unclear {sum(b=='?' for _,b,*_ in R)}; {1000*(time.time()-t0)/len(T):.0f} ms each")
        if '+14' in v: 
            for a,b,q,c,_ in R:
                if a!=b: print('     ',a,'->',b,repr(c[:20]),q)
S="You are Thunai, a helpful assistant. Answer briefly, in simple and correct English.\nGrammar: give the corrected sentence first, then the main mistake in one line.\nRephrasing: give only the professional version.\nLinux and code: give the command or code in a code block, with one line of explanation.\nIf you are not sure, say so. Never invent facts or numbers."
SL="Correct or reword the user's sentence. Reply with the corrected or reworded sentence only."
print('\n== LFM answers')
for q in [x[1] for x in load('test.tsv')[:16]]:
    r=post(8081,'/completion',{'prompt':IM(SL,[],q),'n_predict':60,'temperature':0,'repeat_penalty':1.05}); print(' ',q,'=>',r['content'].strip().replace('\n',' / ')[:200])
print('\n== Qwen3.5 2B answers, thinking off')
Q=lambda q:f"<|im_start|>system\n{S}<|im_end|>\n<|im_start|>user\n{q}<|im_end|>\n<|im_start|>assistant\n<think>\n\n</think>\n\n"
for q in ["Rephrase this professionally: I told you many times but you did not send the report","What is the difference between insmod and modprobe?","Write a device tree node for a GPIO LED","Correct my English: I am having two brothers","A train leaves at 14:20 and takes 2 hours 55 minutes. When does it arrive?"]:
    r=post(8082,'/completion',{'prompt':Q(q),'n_predict':200,'temperature':0.3}); t=r['timings']; print(f"  {q} => [{t['predicted_per_second']:.1f} tok/s write, {t['prompt_per_second']:.0f} read] {r['content'].strip()[:500]!r}")
