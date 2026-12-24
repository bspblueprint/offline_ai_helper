#!/usr/bin/env python3
"""Makes app/src/main/assets/words.bin and words-us.bin: how each English word sounds, in the sounds Piper's voices know.

Usage: tools/make-words.py lexicon-gb-en.txt; tools/make-words.py lexicon-us-en.txt us
The file is packed with gzip, but isn't called .gz: Android's build tools unpack .gz files and rename them.
The word list comes from Kokoro's voice pack (Apache-2.0): kokoro-int8-multi-lang-v1_0.tar.bz2 of sherpa-onnx's tts-models release.
Technical words come from tools/extra-words.txt and win over it. Most voices the app offers learned British sounds,
the American ones too. The lighter ones, Kathleen and Danny, learned American sounds and say "lick" for "log" with the British ones.
"""
import gzip, os, re, sys

here = os.path.dirname(os.path.abspath(__file__))
# Kokoro writes some sounds with one letter
long = {"A": "eɪ", "I": "aɪ", "O": "əʊ", "Q": "əʊ", "W": "aʊ", "Y": "ɔɪ", "ʧ": "tʃ", "ʤ": "dʒ", "ᵊ": "ə", "ɛː": "eə"}

us = sys.argv[2:] == ["us"]
long_us = {"A": "eɪ", "I": "aɪ", "O": "oʊ", "W": "aʊ", "Y": "ɔɪ", "ʧ": "tʃ", "ʤ": "dʒ", "ᵊ": "ə"}


def american(s):
    """Kokoro's American sounds as espeak writes them, which is what Piper learned."""
    for a, b in long_us.items():
        s = s.replace(a, b)
    s = s.replace("ɜɹ", "ɜː").replace("ɔɹ", "oːɹ")
    s = re.sub("əɹ(?![ˈˌ]?[aeiouæɑɐəɛɜɪɔʊʌᵻ])", "ɚ", s)
    s = re.sub("ɔ(?!ɪ)", "ɔː", s).replace("ɑ", "ɑː").replace("u", "uː")
    return re.sub("i(?!$)", "iː", re.sub("([ˈˌ])i$", r"\1iː", s))


def from_british(s):
    for a, b in (("əʊ", "oʊ"), ("ɒ", "ɑː"), ("eə", "ɛɹ"), ("ɪə", "ɪɹ")):
        s = s.replace(a, b)
    return re.sub("a(?![ɪʊ])", "æ", s)


words = {}
for line in open(sys.argv[1], encoding="utf-8"):
    word, *sounds = line.split()
    word = word.lower()
    if not re.fullmatch(r"[a-z]+(?:'[a-z]+)?", word) or word in words:
        continue
    s = "".join(sounds)
    if us:
        words[word] = re.sub("^ə", "ɐ", american(s))
        continue
    for a, b in long.items():
        s = s.replace(a, b)
    words[word] = re.sub("^ə(?!ʊ)", "ɐ", s)
for line in open(os.path.join(here, "extra-words.txt"), encoding="utf-8"):
    if not line.startswith("#") and line.strip():
        word, s = line.rstrip("\n").split("\t")
        words[word] = from_british(s) if us else s

out = os.path.join(here, "..", "app", "src", "main", "assets", "words-us.bin" if us else "words.bin")
data = "".join(f"{w}\t{words[w]}\n" for w in sorted(words, key=lambda w: w.encode())).encode()
with open(out, "wb") as f, gzip.GzipFile("", "wb", 9, f, 0) as g:
    g.write(data)
print(len(words), "words,", len(data), "bytes,", os.path.getsize(out), "packed")
