import json,sys,urllib.request
m,mode=sys.argv[1:3]
def post(p,b):
    r=urllib.request.Request('http://127.0.0.1:8081'+p,json.dumps(b).encode(),{'Content-Type':'application/json'}); return json.load(urllib.request.urlopen(r,timeout=900))
S="You are Thunai, a helpful assistant. Answer briefly, in simple and correct English. If you are not sure, say so. Never invent facts or numbers."
P={'temperature':0,'repeat_penalty':1.05} if mode!='card' else {'temperature':1.0,'top_p':.95,'top_k':64,'seed':1}
Q=["Make this professional: send me the file fast.\n\n(Reply with the professional version only.)","Rewrite this as a formal email to the customer: fix will come next week\n\n(Reply with the professional version only.)",
"Which Linux command lists the I2C buses?\n\n(Give the command or code in a code block first, then one or two lines of explanation.)","What does -EPROBE_DEFER mean in the Linux kernel?","What is the difference between insmod and modprobe?",
"Write a C function to set bit 5 of a register\n\n(Give the command or code in a code block first, then one or two lines of explanation.)","My board hangs at \"Starting kernel\". What should I check?","Write a shell loop that renames all .txt files to .md.\n\n(Give the command or code in a code block first, then one or two lines of explanation.)",
"If a UART clock runs at 24 MHz with 16x oversampling, what divider gives 115200 baud?","Translate this to Tamil: The meeting is at five","Explain what a mutex is and when to use a spinlock instead.","What is the capital of Australia?","Explain the grammar mistake: He go to school yesterday","How can I say politely that I disagree in a meeting?","What is a device tree?"]
for q in Q:
    r=post('/v1/chat/completions',{'messages':([] if mode=='none' else [{'role':'system','content':S}])+[{'role':'user','content':q}],'max_tokens':260,'chat_template_kwargs':{'enable_thinking':False},**P})
    print('ANS',m,mode,'|',q.split('\n')[0][:60],'|',json.dumps(r['choices'][0]['message'].get('content'),ensure_ascii=False)[:520])
