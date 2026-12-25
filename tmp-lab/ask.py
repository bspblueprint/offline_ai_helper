import json,sys,urllib.request
m=sys.argv[1]
def post(p,b):
    r=urllib.request.Request('http://127.0.0.1:8081'+p,json.dumps(b).encode(),{'Content-Type':'application/json'}); return json.load(urllib.request.urlopen(r,timeout=600))
S="You are Thunai, a helpful assistant on a phone. Answer directly and briefly, in plain words."
k={'enable_thinking':False}
if 'gemma' in m:
    t=post('/apply-template',{'messages':[{'role':'system','content':'SYS'},{'role':'user','content':'U1'},{'role':'assistant','content':'A1'},{'role':'user','content':'U2'}],'chat_template_kwargs':k}); print('TEMPLATE',json.dumps(t['prompt']))
for q in ["Correct my English: I am having two brothers.","Make this professional: send me the file fast.","Rewrite this as a formal email to the customer: fix will come next week","Which Linux command lists the I2C buses?","What does -EPROBE_DEFER mean?","What is the difference between insmod and modprobe?","Write a C function to set bit 5 of a register","My board hangs at \"Starting kernel\". What should I check?","Write a shell loop that renames all .txt files to .md.","If a clock runs at 24 MHz, what divider gives 115200 baud?","Translate this to Tamil: The meeting is at five","What is the past tense of go?"]:
    r=post('/v1/chat/completions',{'messages':[{'role':'system','content':S},{'role':'user','content':q}],'temperature':0,'max_tokens':220,'chat_template_kwargs':k})
    c=r['choices'][0]['message']; print('ANS',m,'|',q,'|',json.dumps(c.get('content'),ensure_ascii=False)[:900], '| THOUGHT' if c.get('reasoning_content') else '')
