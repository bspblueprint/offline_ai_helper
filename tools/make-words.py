#!/usr/bin/env python3
"""Makes app/src/main/assets/words.bin: how each English word sounds, in the sounds Piper's voices know.

Usage: tools/make-words.py lexicon-gb-en.txt
The file is packed with gzip, but isn't called .gz: Android's build tools unpack .gz files and rename them.
The word list comes from Kokoro's voice pack (Apache-2.0): kokoro-int8-multi-lang-v1_0.tar.bz2 of sherpa-onnx's tts-models release.
Technical words come from tools/extra-words.txt and win over it. The voices the app offers all learned British sounds, the American ones too.
"""
import gzip, os, re, sys

here = os.path.dirname(os.path.abspath(__file__))
# Kokoro writes some sounds with one letter
long = {"A": "eɪ", "I": "aɪ", "O": "əʊ", "Q": "əʊ", "W": "aʊ", "Y": "ɔɪ", "ʧ": "tʃ", "ʤ": "dʒ", "ᵊ": "ə", "ɛː": "eə"}

words = {}
for line in open(sys.argv[1], encoding="utf-8"):
    word, *sounds = line.split()
    word = word.lower()
    if not re.fullmatch(r"[a-z]+(?:'[a-z]+)?", word) or word in words:
        continue
    s = "".join(sounds)
    for a, b in long.items():
        s = s.replace(a, b)
    words[word] = re.sub("^ə(?!ʊ)", "ɐ", s)
for line in open(os.path.join(here, "extra-words.txt"), encoding="utf-8"):
    if not line.startswith("#") and line.strip():
        word, s = line.rstrip("\n").split("\t")
        words[word] = s

out = os.path.join(here, "..", "app", "src", "main", "assets", "words.bin")
data = "".join(f"{w}\t{words[w]}\n" for w in sorted(words, key=lambda w: w.encode())).encode()
with open(out, "wb") as f, gzip.GzipFile("", "wb", 9, f, 0) as g:
    g.write(data)
print(len(words), "words,", len(data), "bytes,", os.path.getsize(out), "packed")
