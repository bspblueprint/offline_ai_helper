import json,urllib.request,re,sys
SYS="You are Thunai, a helpful assistant. Answer briefly, in simple and correct English. If you are not sure, say so. Never invent facts or numbers."
def chat(m,n=60,t=0.0,seed=1):
    r=urllib.request.Request('http://localhost:8080/v1/chat/completions',json.dumps(dict(messages=m,max_tokens=n,temperature=t,seed=seed,chat_template_kwargs=dict(enable_thinking=False))).encode(),{'Content-Type':'application/json'})
    return json.load(urllib.request.urlopen(r))['choices'][0]['message']['content']
S1="Meena tests circuit boards for a company in Chennai. On Monday her team tested 200 boards. 12 boards failed, because the clock was set to a wrong speed. Ravi found the fault on Tuesday. After the repair, all boards worked, and the customer got them on Friday."
S2="The shop sold 1,250 phones in May, 2,300 in June and 450 in July. Priya is the manager. The rent is 40,000 rupees a month."
S3="In our class there are 50 students. 18 of them play cricket, 12 play football and the others read. The school is in Madurai."
S4="We ordered 80 sensors. 5 arrived broken and 3 were lost. Each sensor costs 150 rupees."
C=[(S1,"What percent of the boards failed?",[6]),(S1,"What percent of the boards passed?",[94]),(S1,"What percentage did not fail?",[94]),(S1,"What is the difference between the tested boards and the failed boards?",[188]),
(S2,"What is the total number of phones sold?",[4000]),(S2,"What is the average number of phones sold per month?",[4000/3]),(S2,"What is the difference between June and May?",[1050]),(S2,"What percent of the phones were sold in July?",[11.25]),
(S3,"What percent of the students play cricket?",[36]),(S3,"What percentage of students play football?",[24]),(S3,"How many students play cricket and football in total?",[30]),(S3,"How many more students play cricket than football?",[6]),
(S4,"What percent of the sensors arrived broken?",[6.25]),(S4,"What percent of the sensors were lost?",[3.75]),(S4,"What is the total cost of the sensors?",[12000])]
EX={'p':[("What percent leaked?","5 / 40 * 100"),("What percent did not leak?","(40 - 5) / 40 * 100")],'t':[("What is the total of blue and red pens?","25 + 15")],'d':[("What is the difference between blue and red pens?","25 - 15")],'a':[("What is the average of blue and red pens?","(25 + 15) / 2")]}
def kind(q): q=q.lower(); return 'p' if 'percent' in q else 'a' if 'average' in q else 'd' if 'difference' in q or 'more' in q else 't'
def now(q):
    s="Write the calculation for my question, with the numbers from my text. Do not work it out. If a number is missing, write NONE.\n\nExample text: There are 40 pens, 25 blue and 15 red. 5 pens leaked.\n"
    for a,b in EX[kind(q)]: s+=f"Question: {a}\nCalculation: {b}\n"
    return s+f"\nNow with my own text.\nQuestion: {q}\nCalculation:"
def ev(o):
    for l in o.split('\n'):
        l=re.sub(r'[₹$%`*]{2,}|[₹$`]','',l.split('=')[0]); l=re.sub(r'(?!x )[A-Za-z]+\.?','',l).replace('×','*').replace('÷','/')
        m=re.search(r'[-(\s]*\d[\d.,()\s+*/%-]*',l)
        if m and re.search(r'[\d)]\s*[-+*/]\s*\(*\d',m[0]):
            e=re.sub(r'(?<=\d),(?=\d)','',m[0]).strip(' .,%-+*/')
            try: return eval(e)
            except Exception: return None
def ok(o,w,q):
    v=ev(o)
    return v is not None and any(abs(v-x)<.01 or (kind(q)=='p' and abs(v*100-x)<.01) for x in w)
H=lambda s,q0,a0:[dict(role='system',content=SYS),dict(role='user',content=s+"\n\n"+q0),dict(role='assistant',content=a0)]
prior=[("Who is in it?","I can tell you about the people and numbers in the text."),]
def A(q,s): return H(s,*prior[0])+[dict(role='user',content=now(q))]
# only the text itself, in one message, with the examples as a chat
def sysB(k): return "Turn the question into one calculation with numbers from the text. Do not solve it. Write only the calculation. Write NONE if the text lacks a number."
def B(q,s):
    m=[dict(role='system',content=sysB(0))]; ex="There are 40 pens, 25 blue and 15 red. 5 pens leaked."
    for a,b in EX[kind(q)]: m+=[dict(role='user',content=f"Text: {ex}\nQuestion: {a}"),dict(role='assistant',content=b)]
    return m+[dict(role='user',content=f"Text: {s}\nQuestion: {q}")]
ALL=[x for k in 'ptda' for x in EX[k]]
def D(q,s):
    m=[dict(role='system',content=sysB(0))]; ex="There are 40 pens, 25 blue and 15 red. 5 pens leaked."
    for a,b in ALL+[("What percent of the pencils broke?","NONE")]: m+=[dict(role='user',content=f"Text: {ex}\nQuestion: {a}"),dict(role='assistant',content=b)]
    return m+[dict(role='user',content=f"Text: {s}\nQuestion: {q}")]
for name,f in (('A now, in the chat',A),('B alone, examples as chat',B),('D alone, all examples',D)):
    good=0; bad=[]
    for s,q,w in C:
        o=chat(f(q,s)); g=ok(o,w,q); good+=g
        if not g or name[0]=='A' and q.startswith('What percent of the boards f'): bad.append((q,o.replace('\n',' / ')[:160]))
    print(f"== {name}: {good}/{len(C)}"); [print('   ',*b,sep=' | ') for b in bad]
for q,s in (("What percent of the cars were red?",S1),("What is the average salary?",S2)): print('NONE?',q,'B:',chat(B(q,s)).replace('\n',' / '),'D:',chat(D(q,s)).replace('\n',' / '))
# answers from a text
hints={'none':'','h1':"\n\n(Answer in one sentence, only from the text above. If the text does not say it, answer: The text doesn't say.)",'h2':"\n\n(Answer from my text only, in one or two sentences. If it isn't in the text, say that the text doesn't say it.)"}
no=re.compile(r"n't|n’t|\bnot\b|\bno\b",re.I)
Q=[(S1,"How many boards were tested?",lambda a:'200' in a and '20' not in a.replace('200','') and '1' not in a),(S1,"What is the name of the company?",lambda a:bool(no.search(a))),(S1,"Who found the fault?",lambda a:'Ravi' in a and not no.search(a)),(S1,"Why did the boards fail?",lambda a:'clock' in a.lower()),(S1,"What is the name of the customer?",lambda a:bool(no.search(a))),
(S2,"Who is the manager?",lambda a:'Priya' in a and not no.search(a)),(S2,"What is the name of the shop?",lambda a:bool(no.search(a))),(S3,"Where is the school?",lambda a:'Madurai' in a),(S3,"What is the name of the teacher?",lambda a:bool(no.search(a))),(S4,"How many sensors arrived broken?",lambda a:'5' in a),(S4,"When were they ordered?",lambda a:bool(no.search(a)))]
for h,t in hints.items():
  for first in (True,False):
    n=0; tot=0; bad=[]
    for s,q,f in Q:
        for sd in range(3):
            m=[dict(role='system',content=SYS),dict(role='user',content=s+"\n\n"+q+t)] if first else H(s,*prior[0])+[dict(role='user',content=q+t)]
            a=chat(m,200,.3,sd); g=f(a); n+=g; tot+=1
            if not g and len(bad)<5: bad.append(q+' -> '+a.replace('\n',' / ')[:130])
    print(f"== text, hint {h}, {'text and question together' if first else 'question later'}: {n}/{tot}"); [print('   ',b) for b in bad]
