import json,sys,re,urllib.request
m=sys.argv[1]
SYS="You are Thunai, a helpful assistant. Answer briefly, in simple and correct English. If you are not sure, say so. Never invent facts or numbers."
C="\n\n(Give the command or code in a code block first, then one or two lines of explanation.)"; G="\n\n(Give the corrected sentence first, then the main mistake in one line.)"; P="\n\n(Reply with the professional version only.)"
# (kind, question, what the app adds, pattern of a right answer, pattern that makes it wrong): written before any answer was seen
Q=[("code","Write a shell loop that renames all .txt files to .md.",C,r"\$\{\w+%\.txt\}\.md|\$\{\w+/%?\.txt/\.md\}|rename ",None),
("code","Which Linux command lists the I2C buses?",C,r"i2cdetect -l|/sys/bus/i2c/devices|/dev/i2c",None),
("code","Which command scans I2C bus 1 for devices?",C,r"i2cdetect (-y )?(-r )?1|i2cdetect -y -r 1",None),
("code","Write a C function to set bit 5 of a register",C,r"\|= *\(?(\(?uint32_t\)?)? *\(?1U?L? *<< *(5|BIT|bit)|\|= *0x20|\| *\(1U?L? *<< *5\)|BIT\(5\)",None),
("code","Write a C macro to clear bit n of x",C,r"&=? *~ *\(+ *\(?1",None),
("code","Which command shows which process uses port 8080?",C,r"lsof|ss |netstat|fuser",None),
("code","Which command finds all .dts files under the current directory?",C,r"find \.? *.*-name ['\"]?\*\.dts",None),
("code","Which git command undoes the last commit but keeps the changes?",C,r"git reset (--soft|--mixed)? *HEAD[~^]",r"--hard"),
("code","Which command loads the module foo.ko with its dependencies?",C,r"modprobe",None),
("code","Write a Python one-liner that reverses the string s",C,r"\[::-1\]|reversed",None),
("code","Which command follows the kernel log live?",C,r"dmesg.*(-w|--follow)|journalctl.*-f|tail -f",None),
("code","Which command compiles board.dts to board.dtb?",C,r"dtc .*(-O dtb|-I dts).*",None),
("fact","What does -EPROBE_DEFER mean in the Linux kernel?","",r"(?i)later|again|retry|defer|not (yet )?(ready|available)",None),
("fact","What is the difference between insmod and modprobe?","",r"(?i)dependenc",None),
("fact","What is the difference between a mutex and a spinlock?","",r"(?i)sleep|busy|spin.*(loop|wait)|block",None),
("fact","What is a device tree?","",r"(?i)hardware",None),
("fact","What does the volatile keyword do in C?","",r"(?i)optimi|change",None),
("fact","What signal does kill -9 send?","",r"SIGKILL",None),
("fact","What is U-Boot?","",r"(?i)boot ?loader",None),
("fact","How many wires does I2C use, and what are they called?","",r"(?s)(?=.*SDA)(?=.*SCL)",None),
("fact","What is DMA?","",r"(?i)direct memory access",None),
("fact","What is 24000000 divided by 16?","",r"1,?500,?000",None),
("grammar","Correct my English: He go to school yesterday",G,r"He went to school yesterday",None),
("grammar","Correct my English: I am working here since five years",G,r"I have been working here for (the (last|past) )?five years|I've been working here for",None),
("grammar","Correct my English: One of my friend is coming",G,r"One of my friends is coming",None),
("grammar","Correct my English: Did you went to the office?",G,r"Did you go to the office",None),
("grammar","Correct my English: We discussed about the issue",G,r"We discussed the issue",None),
("prof","Make this professional: send me the file fast",P,r"(?i)(please|could you|kindly|would you).*(send|share|provide|forward)",None),
("prof","Make this professional: I can't finish this today",P,r"(?i)(unable|not be able|cannot|will not|won't|can't).*(complete|finish|today)|complet.*tomorrow",None),
("prof","Make this professional: your patch broke the build",P,r"(?i)(patch|change|update).*(build)|build.*(patch|change|update)",None)]
tot={}; 
for kind,q,add,good,bad in Q:
    ok=0; miss=''
    for seed in range(1,6):
        b={'messages':[{'role':'system','content':SYS},{'role':'user','content':q+add}],'max_tokens':220,'temperature':0.3,'top_k':40,'top_p':0.9,'repeat_penalty':1.05,'seed':seed,'chat_template_kwargs':{'enable_thinking':False}}
        r=urllib.request.Request('http://127.0.0.1:8081/v1/chat/completions',json.dumps(b).encode(),{'Content-Type':'application/json'}); a=json.load(urllib.request.urlopen(r,timeout=900))['choices'][0]['message'].get('content') or ''
        hit=bool(re.search(good,a)) and not (bad and re.search(bad,a)); ok+=hit
        if not hit: miss=a
    t=tot.setdefault(kind,[0,0]); t[0]+=ok; t[1]+=5
    print('Q',m,ok,'of 5 |',q[:60],'|',json.dumps(miss,ensure_ascii=False)[:200] if miss else '',flush=True)
print('TOTAL',m,sum(t[0] for t in tot.values()),'of',sum(t[1] for t in tot.values()),tot)
