# SetFit's method: pairs of sentences pull a sentence encoder together or apart, then a logistic regression sits on its output.
import sys,random,time,os,numpy as np,torch
from sentence_transformers import SentenceTransformer,InputExample,losses,models
from torch.utils.data import DataLoader
from sklearn.linear_model import LogisticRegression
from data import TRAIN; from norm import norm; from ngram import L,load,rep
name=sys.argv[1]; random.seed(1); torch.manual_seed(1); torch.set_num_threads(4)
if 'mobilebert' in name:
    t=models.Transformer(name,max_seq_length=48); m=SentenceTransformer(modules=[t,models.Pooling(t.get_word_embedding_dimension())],device='cpu')
else: m=SentenceTransformer(name,device='cpu'); m.max_seq_length=48
X=[norm(s) for s,_ in TRAIN]; Y=[L.index(l) for _,l in TRAIN]; by={i:[x for x,y in zip(X,Y) if y==i] for i in range(6)}
def ev(tag):
    h=LogisticRegression(C=10,max_iter=3000,class_weight='balanced').fit(m.encode(X,normalize_embeddings=True),Y)
    for f in ['test.tsv','spoken.tsv']: T=load(f); rep(f"{name} {tag} {f}",h.predict_proba(m.encode([norm(s) for s,_ in T],normalize_embeddings=True)),T)
print('parameters',sum(p.numel() for p in m.parameters())/1e6,'M',flush=True); ev('as it comes')
P=[]
for _ in range(1000):
    for lab in (1.0,0.0):
        a=random.randrange(6); b=a if lab else random.choice([k for k in range(6) if k!=a]); P.append(InputExample(texts=[random.choice(by[a]),random.choice(by[b])],label=lab))
random.shuffle(P); t0=time.time()
m.fit([(DataLoader(P,batch_size=16,shuffle=True),losses.CosineSimilarityLoss(m))],epochs=int(sys.argv[2]),warmup_steps=30,optimizer_params={'lr':float(sys.argv[3])},show_progress_bar=False)
print('trained in',round(time.time()-t0),'s',flush=True); ev('trained')
try:
    tr=m[0].auto_model.eval(); tok=m.tokenizer; e=tok(["open youtube please now"],return_tensors='pt')
    torch.onnx.export(tr,(e['input_ids'],e['attention_mask']),'m.onnx',input_names=['a','b'],output_names=['o'],dynamic_axes={'a':{0:'n',1:'s'},'b':{0:'n',1:'s'}},opset_version=14,dynamo=False)
    from onnxruntime.quantization import quantize_dynamic,QuantType; quantize_dynamic('m.onnx','q.onnx',weight_type=QuantType.QInt8)
    import onnxruntime as o; so=o.SessionOptions(); so.intra_op_num_threads=2; s=o.InferenceSession('q.onnx',so); ts=[]
    for x,_ in load('test.tsv')*3:
        q=tok([norm(x)],return_tensors='np'); t=time.perf_counter(); s.run(None,{'a':q['input_ids'].astype('int64'),'b':q['attention_mask'].astype('int64')}); ts.append((time.perf_counter()-t)*1e3)
    print(f"int8 file {os.path.getsize('q.onnx')/1e6:.1f} MB, {np.median(ts):.1f} ms each on 2 threads")
except Exception as ex: print('export failed',repr(ex)[:300])
