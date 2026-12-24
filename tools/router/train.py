#!/usr/bin/env python3
"""Trains the router and writes app/src/main/assets/router.bin. Needs numpy and scikit-learn.

The router looks at pieces of words (2 to 5 letters) and at words and pairs of words, so a word that speech to text got a little wrong
still looks like the right one. route/Router.kt reads the file and must cut a sentence up in the same way.
"""
import math, os, re, struct, sys
import numpy as np
from sklearn.linear_model import LogisticRegression
from data import TRAIN
KINDS = ['app', 'phone', 'web', 'notes', 'chat', 'hard']
BUCKETS = 1 << 15
here = os.path.dirname(os.path.abspath(__file__)); root = os.path.join(here, '..', '..')

def norm(s): return re.sub(r' +', ' ', re.sub(r'[^a-z0-9 ]', ' ', s.lower().replace("'", ''))).strip()

def bucket(s):
    h = 0x811c9dc5
    for b in s.encode(): h = ((h ^ b) * 0x01000193) & 0xffffffff
    return (h ^ (h >> 15)) % BUCKETS

def pieces(s):
    """Two lists of buckets: pieces of words, and words with pairs of words."""
    words = norm(s).split(); a = []; b = []
    for w in words:
        w = f' {w} '
        for n in range(2, 6): a += [bucket('c' + w[i:i + n]) for i in range(max(0, len(w) - n + 1))]
    b += [bucket('w' + w) for w in words] + [bucket('w' + x + ' ' + y) for x, y in zip(words, words[1:])]
    return a, b

def counts(l):
    c = {}
    for i in l: c[i] = c.get(i, 0) + 1
    return c

def vector(s, idf):
    v = np.zeros(BUCKETS)
    for l in pieces(s):
        c = counts(l); part = {i: (1 + math.log(n)) * idf[i] for i, n in c.items()}
        size = math.sqrt(sum(x * x for x in part.values())) or 1
        for i, x in part.items(): v[i] += x / size
    return v

def main():
    df = np.zeros(BUCKETS)
    for s, _ in TRAIN:
        a, b = pieces(s)
        for i in set(a) | set(b): df[i] += 1
    # stored as bytes, so trained with what the bytes hold
    idf = np.log((1 + len(TRAIN)) / (1 + df)) + 1; istep = idf.max() / 255; ib = np.round(idf / istep).astype(np.uint8); idf = ib * istep
    X = np.stack([vector(s, idf) for s, _ in TRAIN]); y = [KINDS.index(k) for _, k in TRAIN]
    m = LogisticRegression(C=50, max_iter=5000, class_weight='balanced').fit(X, y)
    step = np.abs(m.coef_).max() / 127; W = np.round(m.coef_ / step).astype(np.int8)
    with open(os.path.join(root, 'app/src/main/assets/router.bin'), 'wb') as f:
        f.write(struct.pack('<4sIIff', b'RTR1', BUCKETS, len(KINDS), istep, step)); f.write(struct.pack('<6f', *m.intercept_)); f.write(ib.tobytes()); f.write(W.tobytes())
    for name in ('typed', 'spoken'):
        T = [l.rstrip('\n').split('\t') for l in open(os.path.join(root, f'app/src/test/resources/router-{name}.tsv'))]
        z = np.stack([vector(s, idf) for _, s in T]) @ (W.T * step) + m.intercept_; p = np.exp(z - z.max(1, keepdims=True)); p /= p.sum(1, keepdims=True)
        t = np.array([KINDS.index(k) for k, _ in T]); g = p.argmax(1); c = p.max(1)
        print(f'{name}: {np.mean(g == t) * 100:.1f}% of {len(T)};', ' '.join(f'{k} {np.mean(g[t == i] == i) * 100:.0f}%' for i, k in enumerate(KINDS)),
              ''.join(f'; from {th}: {np.mean(c >= th) * 100:.0f}% of them, {np.mean((g == t)[c >= th]) * 100:.1f}% right' for th in (.5, .6, .7, .8)))
        if '-v' in sys.argv:
            for (k, s), gi, ci in zip(T, g, c):
                if KINDS[gi] != k: print(f'   {ci:.2f} {k} -> {KINDS[gi]}: {s}')
if __name__ == '__main__': main()
