# Thunai

Thunai (Tamil for "companion") is a general AI assistant for Android that runs a small language model on the phone itself, with no account and, apart from optional small lookups, no internet. It helps with everyday questions, writing, learning, planning, ideas and code, and answers from your own notes and documents. You can type or speak.

## What it does

- **Chats offline** with a small model run by [llama.cpp](https://github.com/ggml-org/llama.cpp) on the phone's processor. Models are downloaded once, the first time, from Hugging Face:
  - Qwen2.5 1.5B Instruct (Q4_K_M, about 1.1 GB): the default.
  - Qwen2.5 Coder 1.5B Instruct (about 1.1 GB): more code, shell and device tree.
  - Llama 3.2 1B Instruct (about 810 MB): quick, good at plain English.
  - Qwen2.5 0.5B Instruct (about 490 MB): about 3 times faster, more mistakes.
  - Llama 3.2 3B Instruct (about 2 GB): stronger, about half as fast.
  - Phi-4 mini Instruct (3.8B, about 2.5 GB): for maths and reasoning, about 40% of the speed of the first one. Needs about 3.5 GB of free memory.

  Several can be kept; one is in memory at a time. Pick it from the message box at any time; the chat stays.
- **A router before the model:** a tiny classifier decides what you want. Opening an app, the time, the date and other phone facts are done at once, without the model. See "The router".
- **Auto:** Thunai chooses the model for each question. A small one stays loaded and answers fast; for hard maths and reasoning, Phi-4 mini or Llama 3.2 3B takes over, if you have downloaded one, it isn't too heavy for the phone, and enough memory is free. Pick a model yourself in the message box and it answers everything.
- **Arm's routines:** on phones, llama.cpp is built with [KleidiAI](https://github.com/ARM-software/kleidiai). With Qwen2.5 1.5B on an ARM server it wrote 20% faster and read 12% faster; phones may differ.
- **Quick to start:** the model reads its instructions once; later starts take that over from a small file. On a phone with only 2 fast cores, Auto prefers the quicker Llama 3.2 1B.
- **Fast cores only:** Thunai answers on the phone's fast processor cores (2 on a Realme X, 4 on a Pixel 9a). Settings › Models and downloads can change the number.
- **Answers from your notes:** add text files, logs, code or PDFs (datasheets). The app splits them into parts and keeps a search index on the phone. For each question, the best matching parts are given to the model, and the answer says which file it used.
- **Knows what the phone knows:** a question that can need it carries the phone's date and time, so the model doesn't make them up. Questions about the battery, storage, memory, internet connection, phone model, language or next alarm carry those too. All of it stays on the phone.
- **Opens apps:** say or type "open YouTube". This doesn't use the model. If the name could mean several apps, or was only half understood, Thunai asks. The list of your apps stays on the phone.
- **Looks up small things** when the phone is online, so that a small model can answer them too: "who is…", news, the weather in a town, and money rates. See "What is sent". It can be switched off in Settings, and without internet nothing changes.
- **Voice, offline:** answers are read aloud while the model is still writing, starting with the first few words. The main voice is [Piper](https://github.com/rhasspy/piper): Cori (UK), Kristin, Linda, Norman, John or Bryce (US), 67 MB each. Kathleen and Danny (US) are lighter, for slower phones: about a quarter less work, with a plainer sound. Every voice has a short sample in the app, to hear before downloading. Android's own voice needs no download and is the backup when the picked voice isn't there. Kokoro is still there for very fast phones. To speak your questions, tap the microphone; the words show while you speak, and it stops when you pause. Parakeet 110M (108 MB) turns speech into text. Everything is run by [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx). English only.
- **Live voice chat:** tap the round button and just talk. It listens, answers aloud while it writes, then listens again, hands-free, until you end it. Tap the circle to cut in.
- **Past chats** are kept on the phone, in the side panel.
- **Updates itself** from this project's GitHub releases. Android asks before it installs.

Chats, notes and voice never leave the phone.

## What is sent

With "Look up small things online" on, and only for a question that `web/WebQuestion.kt` finds fit for it, these words are sent, over HTTPS and without an account or key:

| Question | Goes to | What is sent |
|---|---|---|
| Facts ("who invented the transistor") | Wikipedia | the question's search words |
| News, or facts that change | Google News (and Wikipedia) | the question's search words |
| Weather | Open-Meteo | the town's name, then its position. Never the phone's own location. |
| Money rates | Frankfurter | the two currencies, not the amount |

The services also see the phone's internet address, as every website does. Never sent: earlier messages, notes, voice, anything longer than 160 characters or with line breaks, code, links, e-mail addresses or long numbers, and questions with "my", "this" or board work in them, unless they start with "search for". Each answer shows what was sent.

Models, voices and updates come from Hugging Face and GitHub.

## Voices

The six Piper voices were made from public domain recordings, as the MODEL_CARD in each download says. Kathleen (CC0 recordings) and Danny (CC-BY-SA 4.0) were trained on from the Ryan voice, whose recordings are for non-commercial use: take these two out before selling the app. Many other Piper voices don't allow every use, so check that card before adding one. To add a voice, add a line to `voice/Voices.kt`; to change the voice new installs start with, change `DEFAULT` there. A new voice also needs a sample, `app/src/main/assets/samples/<id>.ogg`.

Piper's voices are made from sounds, not letters. `app/src/main/assets/words.bin` says how 189,000 words sound; `tools/make-words.py` makes it from the word list of Kokoro (Apache-2.0) and `tools/extra-words.txt`, which holds technical words. Kathleen and Danny learned American sounds, so they have a list of their own, `words-us.bin`, made by the same script. If Thunai says a word wrongly, add it there and run the script. Words that aren't in the list are built from their parts, spelled, or read by simple rules, and never left out.

## The router

`route/Router.kt` sorts each request into one of six kinds: open an app, phone facts, web lookup, your notes, chat, or hard maths and reasoning. It is a logistic regression over pieces of words (`assets/router.bin`, 229 KB), trained by `tools/router/train.py` with the sentences of `tools/router/data.py`. To teach it something, add sentences there and run the script.

Tested with 175 other sentences in Indian English, typed, and the same ones spoken by a computer voice and turned into text by the app's speech to text, mistakes included. The test sentences were written by the same hand as the training sentences, so real use will be somewhat worse.

The comparison below was made with the first 702 training sentences, before everyday topics were added:

| | typed | spoken | file |
|---|---|---|---|
| **Word pieces (used)** | 97.1% | 90.3% | 0.2 MB |
| MobileBERT, trained the way SetFit does | 53.7% | 49.7% | 26 MB |
| all-MiniLM-L6-v2, the same way | 98.9% | 92.0% | 23 MB |
| bge-small-en-v1.5, the same way | 99.4% | 89.7% | 34 MB |

With everyday topics added (about 780 sentences) it gets 94.3% of the typed and 86.9% of the spoken ones. It acts only when it is at least 70% sure, which it is for 81% and 73% of them; of those, 100% and 99.2% were right. When it is less sure, the request goes to the ordinary chat model.

## Speech to text

`voice/Voice.kt` runs [Parakeet 110M](https://huggingface.co/nvidia/parakeet-tdt_ctc-110m) (CC-BY-4.0) again and again while someone speaks, and [Silero VAD](https://github.com/snakers4/silero-vad) (MIT) finds the start and the end of the speech. It was picked by a test with 160 recordings of Indian English lectures ([NPTEL](https://github.com/AI4Bharat/NPTEL2020-Indian-English-Speech-Dataset), corrected by hand), on two threads:

| | words wrong | work for 1 s of speech, x86 | on an ARM server |
|---|---|---|---|
| Whisper base.en (before) | 15.2% | 0.125 s | 0.098 s |
| **Parakeet 110M** | 15.1% | 0.033 s | 0.019 s |
| Parakeet 0.6B v2 (660 MB) | 14.2% | 0.134 s | 0.058 s |
| Whisper small.en | 14.7% | 0.671 s | |
| Moonshine base v2 | 21.1% | 0.045 s | |
| Kroko streaming | 25.9% | 0.059 s | |
| NeMo streaming 480 ms | 30.5% | 0.158 s | |
| Moonshine tiny v2 | 41.2% | 0.028 s | |
| Zipformer streaming (2023-06-26) | 48.3% | 0.150 s | |

`voice/HeardText.kt` puts right what is usually misheard in this field, like "U Art" for UART. Add a line there for more.

## Limits

A model this small is good for everyday questions, short writing and explanations, but it makes mistakes on difficult subjects and can invent details. Check what matters, above all about health, money and law. It is most reliable when it answers from your own notes. It can't read scanned PDFs or pictures.

## Building

GitHub Actions builds the APK on every push (`.github/workflows/build.yml`). Builds of `main` are published as releases, signed with a permanent key that is locked with the `KEYSTORE_PASSWORD` secret (at least 16 characters). Other builds also run on a test Android 11 phone with real models.

## Licences

llama.cpp (MIT), Shaderc, glslang and SPIRV-Tools (Apache-2.0, BSD and others), Qwen2.5 models (Apache-2.0), Llama 3.2 models (Llama 3.2 Community License, Built with Llama), Phi-4 mini (MIT), sherpa-onnx (Apache-2.0), Parakeet 110M by NVIDIA and Suno (CC-BY-4.0), Silero VAD (MIT), Whisper (MIT), Kokoro (Apache-2.0), PdfBox-Android (Apache-2.0), Apache Commons Compress (Apache-2.0).
