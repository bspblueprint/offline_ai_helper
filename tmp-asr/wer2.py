
import sys,re
ones='zero one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen nineteen'.split(); tens='- - twenty thirty forty fifty sixty seventy eighty ninety'.split()
def num(m):
    n=int(m) if len(m)<7 else 0
    def f(n):
        if n<20: return ones[n]
        if n<100: return tens[n//10]+(' '+ones[n%10] if n%10 else '')
        if n<1000: return ones[n//100]+' hundred'+(' '+f(n%100) if n%100 else '')
        return f(n//1000)+' thousand'+(' '+f(n%1000) if n%1000 else '')
    return f(n)
def norm(s):
    s=s.lower().replace('%',' percent ').replace("'re"," are").replace("'s"," is").replace("n't"," not").replace("'ll"," will").replace("'ve"," have").replace("'m"," am").replace("okay","ok").replace("-"," ")
    s=re.sub(r'(\d),(\d)',r'\1\2',s); s=re.sub(r'\d+',lambda m:' '+num(m.group())+' ',s)
    s=re.sub(r"[^a-z ]"," ",s); return [w for w in s.split() if w not in('uh','um','ah')]
def ed(a,b):
    p=list(range(len(b)+1))
    for i,x in enumerate(a,1):
        q=[i]
        for j,y in enumerate(b,1): q.append(min(p[j]+1,q[-1]+1,p[j-1]+(x!=y)))
        p=q
    return p[-1]
o=sys.argv[1]; E=N=A=W=0;af=[]
for l in open(f'r2/{o}.txt'):
    w,d,k,a,fs,t=l.rstrip('\n').split('|',5)
    r=norm(open('nptel/nptel-pure/corrected_txt/'+w[:-3]+'txt').read()); E+=ed(r,norm(t)); N+=len(r); A+=float(d); W+=float(k); af.append(float(a))
print(f"{o:15} WER {100*E/N:.1f}%  work per s of speech {W/A:.3f}  mean after-end {sum(af)/len(af):.0f} ms  clips {len(af)}",flush=True)
