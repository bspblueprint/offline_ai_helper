import json,sys
exec(open('lab.py').read().split("V={")[0])
# the chance the model gives to each label, not only the word it would write
import math
P={
 'A':("Reply with one word, SIMPLE or COMPLEX.\nSIMPLE: correct the grammar or spelling of a short sentence, or reword a short sentence.\nCOMPLEX: everything else: Linux, code, how or why questions, explanations, professional or formal writing.",F,lambda q:q,'SIMPLE','COMPLEX'),
 'B':("Decide who should handle the request. Reply SIMPLE for fixing or rewording one short sentence. Reply COMPLEX for questions, code, Linux, explanations and professional writing.",F,lambda q:f"Request: {q}\nReply SIMPLE or COMPLEX.",'SIMPLE','COMPLEX'),
 'C':("Decide who should handle the request. Reply COMPLEX for questions, code, Linux, explanations and professional writing. Reply SIMPLE for fixing or rewording one short sentence.",[],lambda q:f"Request: {q}\nReply COMPLEX or SIMPLE.",'SIMPLE','COMPLEX'),
 'D':("You sort requests into SIMPLE and COMPLEX.",[],lambda q:f"SIMPLE = fix or reword one short sentence.\nCOMPLEX = question, code, Linux, explanation, professional writing.\n\nRequest: \"{q}\"\nLabel:",'SIMPLE','COMPLEX'),
}
P['Bw']=(P['B'][0],[(f"Request: {a}\nReply SIMPLE or COMPLEX.",b) for a,b in F],P['B'][2],'SIMPLE','COMPLEX')
P['Dw']=(P['D'][0],[(P['D'][2](a),b) for a,b in F],P['D'][2],'SIMPLE','COMPLEX')
P['S']=('Reply with one word, SIMPLE or COMPLEX.\nSIMPLE: correct or reword one short sentence.\nCOMPLEX: everything else.',[],lambda q:q,'SIMPLE','COMPLEX')
P['A']=(P['A'][0],[],P['A'][2],'SIMPLE','COMPLEX')
P['A8']=(P['A'][0],F,P['A'][2],'SIMPLE','COMPLEX')
P['B']=(P['B'][0],[],P['B'][2],'SIMPLE','COMPLEX')
print('begins with',post(8081,'/tokenize',{'content':IM('x',[],'y'),'add_special':True})['tokens'][:4])
tok=lambda t:post(8081,'/tokenize',{'content':t})['tokens']
print('tokens',tok('SIMPLE'),tok('COMPLEX'))
s0,c0=tok('SIMPLE')[0],tok('COMPLEX')[0]
for n,(s,sh,w,a,b) in P.items():
    for f in ('dev.tsv','test.tsv'):
        for k,q in load(f):
            r=post(8081,'/completion',{'prompt':IM(s,sh,w(q)),'n_predict':1,'temperature':0,'cache_prompt':True,'n_probs':3000,'post_sampling_probs':False})
            pr={x['id']:x['logprob'] for x in r['completion_probabilities'][0]['top_logprobs']}
            print(json.dumps(['M',n,f,k,round(pr.get(s0,-30)-pr.get(c0,-30),3),round(pr.get(s0,-30),2),q,r['timings']['prompt_n'],round(r['timings']['prompt_ms'])]))

            w2=post(8081,'/completion',{'prompt':IM(s,sh,w(q)),'n_predict':4,'temperature':0,'cache_prompt':True,'repeat_penalty':1.05})['content']
            print(json.dumps(['W',n,f,k,w2,q]))
