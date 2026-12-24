import numpy as np
from data import TRAIN; from norm import norm
from sklearn.feature_extraction.text import TfidfVectorizer; from sklearn.linear_model import LogisticRegression; from sklearn.pipeline import make_pipeline, make_union
L='app phone web notes chat hard'.split()
def load(f): return [tuple(l.rstrip('\n').split('\t')[::-1]) for l in open(f)]
def rep(name,P,T):
    y=np.array([L.index(l) for _,l in T]); p=P.argmax(1); c=P.max(1); print(f"{name}: {np.mean(p==y)*100:.1f}% of {len(y)}", ' '.join(f"{l} {np.mean(p[y==i]==i)*100:.0f}" for i,l in enumerate(L)), '| sure(>=.6)', f"{np.mean(c>=.6)*100:.0f}% right there {np.mean((p==y)[c>=.6])*100:.1f}%")
if __name__=='__main__':
    import os
    for C in (10,50):
        m=make_pipeline(make_union(TfidfVectorizer(analyzer='char_wb',ngram_range=(2,5),sublinear_tf=True),TfidfVectorizer(ngram_range=(1,2),sublinear_tf=True)),LogisticRegression(C=C,max_iter=3000,class_weight='balanced'))
        X=[norm(s) for s,_ in TRAIN]; m.fit(X,[L.index(l) for _,l in TRAIN])
        for f in ['test.tsv','spoken.tsv']:
            if os.path.exists(f): T=load(f); rep(f"ngram C={C} {f}",m.predict_proba([norm(s) for s,_ in T]),T)
