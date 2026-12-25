import json,subprocess,time,urllib.request,sys
SYS="You are Thunai, a helpful assistant. Answer briefly, in simple and correct English. If you are not sure, say so. Never invent facts or numbers."
SP="\n\n(We are talking aloud: answer in two to four short sentences. No lists, tables or code unless I ask.)"
HOW="\n\n(Give the command or code in a code block first, then one or two lines of explanation.)"
import re
how=re.compile(r"\b(?:command|script|code|write a|how (?:do|to|can)|function|program)\b",re.I)
def ask(q,sys_=SYS,t=0.3,mx=300):
    b=json.dumps({'messages':[{'role':'system','content':sys_},{'role':'user','content':q}],'temperature':t,'max_tokens':mx,'seed':1,'chat_template_kwargs':{'enable_thinking':False}}).encode()
    t0=time.time();r=json.load(urllib.request.urlopen(urllib.request.Request('http://127.0.0.1:8099/v1/chat/completions',b,{'Content-Type':'application/json'}),timeout=600))
    return r['choices'][0]['message']['content'].strip(),r['timings']
def rd(f): 
    for l in open(f,encoding='utf-8'):
        q,x=l.rstrip('\n').split('\x01'); yield q,x.replace('\\n','\n')
if sys.argv[1]=='en':
    for q,x in rd('en.q'):
        h=HOW if how.search(q) else ''
        for n,p in (('without',q+h),('with',q+x+h)):
            if n=='without' and not x: continue
            a,_=ask(p); print('Q %s [%s]\n%s\n--'%(q,n,a),flush=True)
        a,_=ask(q+x+SP); print('Q %s [talk]\n%s\n--'%(q,a),flush=True)
else:
    D="\n\n(We are talking aloud. Answer in Tamil, in two to four short and simple sentences. Write Tamil words in Tamil letters; only technical words and commands stay in English letters. Write numbers as digits. No lists or tables. My words were heard by a machine: if a word looks wrong, go by what I most likely said. If you are not sure of a fact, say so.)"
    B=re.compile(r"\b(?:driver|probe|kernel|board|i2c|spi|uart|gpio|dma|irq|interrupt|u-boot|linux|gdb|device tree|overlay|module|register|sensor|firmware|yocto|bsp|clock|mmc|emmc|ack|dts|dtb)s?\b",re.I)
    V={'t0.3':0.3,'t0':0}
    X={'plain':SP,
     'en':"\n\n(We are talking aloud. Answer in Tamil, in two to four short and simple sentences, in Tamil script. Keep technical words and commands in English letters. No lists or tables. My words were heard by a machine: if a word looks wrong, go by what I most likely said.)",
     'ta':"\n\n(நாம் பேசிக்கொண்டிருக்கிறோம். எளிய தமிழில், இரண்டு முதல் நான்கு சிறிய வாக்கியங்களில் பதில் சொல்லுங்கள். தொழில்நுட்ப வார்த்தைகளும் commands-உம் ஆங்கில எழுத்தில் இருக்கட்டும். பட்டியல் வேண்டாம்.)"}
    for q,x in rd('ta.q'):
        for n,v in V.items():
            a,t=ask(q+x+('\n\n(This is about embedded Linux.)' if B.search(q) else '')+D,t=v); print('Q %s [%s] %.1f tok/s\n%s\n--'%(q,n,t['predicted_per_second'],a),flush=True)
