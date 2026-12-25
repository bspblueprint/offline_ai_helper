# Thunai

Thunai (Tamil for "companion") is a general AI assistant for Android that runs a small language model on the phone itself, with no account and, apart from optional small lookups, no internet. It helps with everyday questions, writing, learning, planning, ideas and code, and answers from your own notes and documents. You can type or speak.

## What it does

- **Chats offline** with two small models, run by [llama.cpp](https://github.com/ggml-org/llama.cpp) on the phone's processor. Both are downloaded once from Hugging Face, loaded in the background when the app opens, and stay loaded. No API keys and no cloud AI.
  - LFM2.5 350M (Q4_K_M, 229 MB) answers short grammar fixes and rewordings.
  - Qwen3.5 2B (Q4_0, 1.3 GB, thinking off) answers everything else. Someone who has the Q4_K_M file of an earlier version goes on with it and is offered this one, which is faster.
  - Gemma 4 E2B by Google (4-bit, 2.6 GB, thinking off) can be picked in its place, in Settings › Models. Only the picked one is loaded. If it doesn't fit in the phone's memory, Thunai goes back to Qwen3.5 and says so.

  Each model is downloaded over several connections at once (4 or 8), shown as parts in the bar. The download goes on with the screen off, waits when the network is gone, and continues from where it was after the app was closed. The finished file is checked against Hugging Face's checksum.

  Each answer shows which one wrote it. Under an answer of LFM2.5, "Ask Qwen3.5" (or the picked model) asks the big one again.
- **Everyday English:** corrects grammar, explains the mistake, and turns a sentence into a professional one.
- **Live numbers with their time:** temperature, NIFTY, SENSEX, shares, gold, silver, oil, Bitcoin and money rates come straight from free sources, never from the model. Without internet the app says that they are not available.
- **Rules before models:** opening an app, the time, the date and other phone facts are done at once, without a model. See "Which model answers".
- **The form ARM likes best:** Qwen3.5 as Q4_0 instead of Q4_K_M. Measured on an ARM server: with the instructions of a newer phone it read 22 to 25% and wrote 9 to 10% faster, without them 58 to 75% and 16 to 30%. Of 150 answers to 30 questions, 117 were right; with the other file 110.
- **Arm's routines:** on phones, llama.cpp is built with [KleidiAI](https://github.com/ARM-software/kleidiai), which newer processors use.
- **The graphics chip, in test APKs only:** they try it once, in a process of its own, alone and sharing the model with the processor. It would answer only where it gave at least 95% of the processor's words and was at least 10% faster, and the processor takes over when it fails. Releases don't contain it until it has been faster on a phone.
- **Finds its own best speed:** once for each model, while the app is open and idle, Thunai measures the thread counts that fit the phone, with and without tying them to the fast cores, and keeps the fastest for reading and for writing. Settings › Models shows the speed before and after. A question ends a measurement at once.
- **Stays loaded:** a quiet notification keeps the models in memory while another app is in front, so that Android doesn't end Thunai. Its button frees the memory, swiping Thunai away closes it, and it can be switched off in Settings › Models.
- **Quick to start:** the model reads its short instructions once; later starts take that over from a small file. Opening apps, the time and live numbers work while it is still being loaded.
- **Fast cores only:** until it has measured, Thunai answers on as many threads as the phone has fast cores (2 on a Realme X, 4 on a Pixel 9a). Settings › Models can change the number.
- **On a Pixel 9, 9a or 9 Pro (Tensor G4) only:**
  - **The fastest way that answers right.** Qwen3.5 on the processor is compared with Gemma 4 E2B in [LiteRT-LM](https://github.com/google-ai-edge/LiteRT-LM), Google's own engine: on the graphics chip and on the processor, with and without guessing ahead (speculative decoding). Each way is tried once on the phone itself, while the app is idle, in a process of its own. It must copy numbers from a long list as well as the same model does on the processor, because this kind of chip is known to change numbers with some engines. When a way fails later, the next one takes over, in the end Qwen3.5.
  - **Asks Android for full speed** while an answer is written (its performance hints), if that was measured to help.
  - **Reads photos** from the camera and the gallery with Gemma 4 (2.6 GB, one file). The part that looks at photos is loaded with the first photo. Photos are kept as small copies in the app and go with their chat.
  - Other phones don't use any of this. The code is `llm/Tensor.kt`, `llm/Way.kt`, `llm/Lite.kt` and `WayTrial.kt`.
- **Answers from your notes:** add text files, logs, code or PDFs (datasheets). The app splits them into parts and keeps a search index on the phone. For each question, the best matching parts are given to the model, and the answer says which file it used.
- **Knows what the phone knows:** a question that can need it carries the phone's date and time, so the model doesn't make them up. Questions about the battery, storage, memory, internet connection, phone model, language or next alarm carry those too. All of it stays on the phone.
- **Opens apps:** say or type "open YouTube". This doesn't use the model. If the name could mean several apps, or was only half understood, Thunai asks. The list of your apps stays on the phone.
- **Looks up small things** when the phone is online, so that a small model can answer them too: "who is…", news, the weather in a town, and money rates. See "What is sent". It can be switched off in Settings, and without internet nothing changes.
- **Voice, offline:** answers are read aloud while the model is still writing, starting with the first few words, by the phone's own voice, in English and Tamil. See "The voice". To speak your questions, tap the microphone; the words show while you speak, and it stops when you pause. Parakeet 110M (108 MB), run by [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx), turns speech into text, in English only.
- **Live voice chat:** tap the robot next to the microphone and just talk. It listens, answers aloud while it writes, then listens again, hands-free, until you end it. A small robot shows whether it listens, thinks or speaks. Tap it to cut in.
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
| Market prices | Yahoo Finance | the index, metal or company name. This is the feed behind its website, without an official promise that it stays, and for personal use. |
| Money rates | Frankfurter | the two currencies, not the amount |

The services also see the phone's internet address, as every website does. Never sent: earlier messages, notes, voice, anything longer than 160 characters or with line breaks, code, links, e-mail addresses or long numbers, and questions with "my", "this" or board work in them, unless they start with "search for". Questions about a text you pasted or about an earlier message are not looked up either. Each answer shows what was sent, and names a source only if the answer came from it.

Models and updates come from Hugging Face and GitHub.

## The voice

Answers are read by the phone's own text-to-speech, in English and Tamil, with voices that work offline (`voice/PhoneVoice.kt`). Each sentence is read in its language. A sentence with any Tamil in it goes to the Tamil voice, which also reads English words. If the Tamil voice isn't on the phone, Thunai says so and opens Android's screen for downloading it. The voices of earlier versions (Piper and Kokoro) are deleted from the phone at the first start.

`voice/SpokenText.kt` prepares the text: units become words ("50 ms", "100 MHz"), code is not read out, and no other word is left out. Under an answer that was read aloud stands how long it took until the first word was heard.

## Sums

Percentages, totals, differences and averages are worked out in code (`maths/Sums.kt`), never by a model. When the numbers are in a text, the model only copies them into a calculation. It counts only if all its numbers are in the text, and the answer shows it: "6%. That is 12 ÷ 200 × 100."

## Self-test

Settings › Models › Run self-test asks 22 fixed questions through the same code as the chat and writes a report: question, expected answer, answer, online source, seconds to the first word, words per second, the text for the voice, and errors. The voice makes the sound of each sentence without playing it. No app is opened, and chats and notes are left out. The report is a text file on the phone, which goes out only when you share it. The questions are in `SelfTest.kt`.

## Which model answers

1. Plain rules (`phone/AppNames.kt`, `phone/PhoneFacts.kt`, `web/WebQuestion.kt`) do apps, time, date, weather and prices without a model.
2. `route/Route.kt` looks whether the request can be a correction or rewording of one short sentence. If not, Qwen3.5 answers at once.
3. If it can, LFM2.5 replies with one label, SIMPLE or COMPLEX. Only a clear SIMPLE is answered by LFM2.5.

Step 2 is needed because LFM2.5 350M can't sort requests by itself. Eight different instructions were measured on 95 daily requests. The one in use says SIMPLE to all 40 simple requests, but also to 53 of the 55 hard ones; the others lost simple ones or were no better.

`app/src/test/resources/routes.tsv` holds 184 daily questions with where they belong. The phone test sends them through all three steps. In doubt a request goes to Qwen3.5: it can do the small ones too, only slower.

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

GitHub Actions builds the APK on every push (`.github/workflows/build.yml`). Builds of `main` are published as releases, signed with a permanent key that is locked with the `KEYSTORE_PASSWORD` secret (at least 16 characters). Other builds also run on a test Android 11 phone with real models. Their APK, "Thunai test" with the number of the pull request, installs beside the released app and has its own chats and models. On a Pixel 9 it opens with a speed test that compares every way to answer, and says on which cores and at which clock the phone really worked.

### The test of the TPU

Test APKs open with a test of the Pixel 9's TPU (Tensor G4), in `app/src/tpu`. Releases have none of it. It runs Gemma 3 1B, compiled for that chip, through Google's own service on the phone, compares it with Gemma 4 E2B on the processor (speed, memory, battery, warmth, and the answers side by side) and makes a report to share. When the TPU doesn't start or stops, the exact messages are in the report, and the processor answers.

- Google has no official way for apps on this chip: its kit begins with the Pixel 10. The code is [pixel-tensor-npu](https://github.com/xThr45hx-npu/pixel-tensor-npu) (MIT), which was tried by its author on a Pixel 9 Pro XL. It is copied to `app/src/tpu/cpp/g4` and works in a process of its own, so that a crash doesn't reach Thunai. It goes through the phone's library `libedgetpu_litert.so` and needs no root.
- Google's LiteRT-LM could do the same with one more library, but that library comes with terms that forbid handing on apps made with it and comparing the TPU with other devices. So it isn't used.
- The test phones on GitHub have no TPU. There it pretends, which tests everything around the TPU but not the TPU.

## Licences

llama.cpp (MIT), Shaderc, glslang and SPIRV-Tools (Apache-2.0, BSD and others), Qwen3.5 2B (Apache-2.0), Gemma 4 E2B by Google (Apache-2.0), LFM2.5 350M by Liquid AI (LFM Open License 1.0), sherpa-onnx (Apache-2.0), Parakeet 110M by NVIDIA and Suno (CC-BY-4.0), Silero VAD (MIT), Whisper (MIT), PdfBox-Android (Apache-2.0), Apache Commons Compress (Apache-2.0). In test APKs also pixel-tensor-npu (MIT) and, if downloaded, Gemma 3 1B by Google (Gemma terms of use).
