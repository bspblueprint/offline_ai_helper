# Thunai

Thunai (Tamil for "companion") is a general AI assistant for Android that runs a small language model on the phone itself, with no account and, apart from optional small lookups, no internet. It helps with everyday questions, writing, learning, planning, ideas and code, and answers from your own notes and documents. You can type or speak.

## What it does

- **Chats offline** with two small models, run by [llama.cpp](https://github.com/ggml-org/llama.cpp) on the phone's processor. Both are downloaded once from Hugging Face, loaded in the background when the app opens, and stay loaded. No API keys and no cloud AI.
  - LFM2.5 350M (Q4_K_M, 229 MB) answers short grammar fixes and rewordings.
  - Gemma 4 E2B by Google (4-bit, 2.6 GB, thinking off) answers everything else. If it doesn't fit in the phone's memory, Thunai says so and can try again.

  Qwen3.5 2B, which answered until version 1.0.96, was taken out for now. Someone who has only that is asked to download Gemma once; the old file stays until its owner deletes it, in the chat or in Settings › Models. To bring it back, put its `ModelChoice` from the Git history (`git log -S"val QWEN" -- "*Models.kt"`) into `llm/Models.kt` with `noThink = true`, and add it to `Models.big`: Settings then offers the choice again.

  Each model is downloaded over several connections at once (4 or 8), shown as parts in the bar. The download goes on with the screen off, waits when the network is gone, and continues from where it was after the app was closed. The finished file is checked against Hugging Face's checksum.

  Each answer shows which one wrote it. Under an answer of LFM2.5, "Ask Gemma 4" asks the big one again.
- **Everyday English:** corrects grammar, explains the mistake, and turns a sentence into a professional one.
- **Live numbers with their time:** temperature, NIFTY, SENSEX, shares, mutual funds, gold, silver, oil, Bitcoin and money rates come straight from free sources, never from the model. When a source has no answer, or there is no internet, the app says so. See "Gold, shares and other money questions".
- **Companies on the stock market:** "What is ITC current price?", "P/E ratio of Infosys", "Tata Motors fundamentals", then just "and its dividend?" or "What about TCS?". The answer is short, so that it can be said aloud, and a card under it shows the price chart (1 month to 5 years), the fundamentals, a few common checks, growth, sales and profit by year, and who owns the shares.
- **Rules before models:** opening an app, the time, the date and other phone facts are done at once, without a model. See "Which model answers".
- **Arm's routines:** on phones, llama.cpp is built with [KleidiAI](https://github.com/ARM-software/kleidiai), which newer processors use.
- **On the processor:** on every phone but a Pixel 9 all answers come from the processor. Nothing looks for a graphics chip there.
- **Finds its own best speed:** once for each model, while the app is open and idle, Thunai measures the thread counts that fit the phone, with and without tying them to the fast cores, and keeps the fastest for reading and for writing. Settings › Models shows the speed before and after. A question ends a measurement at once.
- **Stays loaded:** a quiet notification keeps the models in memory while another app is in front, so that Android doesn't end Thunai. Its button frees the memory, swiping Thunai away closes it, and it can be switched off in Settings › Models.
- **Quick to start:** the model reads its short instructions once; later starts take that over from a small file. Opening apps, the time and live numbers work while it is still being loaded.
- **Fast cores only:** until it has measured, Thunai answers on as many threads as the phone has fast cores (2 on a Realme X, 4 on a Pixel 9a). Settings › Models can change the number.
- **On a Pixel 9, 9a or 9 Pro (Tensor G4) only:**
  - **The graphics chip, or the processor: your choice** in Settings › Models. Gemma 4 E2B runs in [LiteRT-LM](https://github.com/google-ai-edge/LiteRT-LM), Google's own engine, and starts on the graphics chip with guessing ahead (speculative decoding). That is fixed and not looked for on each phone. A Pixel 9a measured, in words a second and seconds to the first word: graphics chip with guessing ahead 18.7 and 0.3, graphics chip 13 and 0.3, processor with guessing ahead 11.2 and 1.2, processor 8.8 and 1.2.
  - **Nothing is tested by itself.** Earlier versions tried each way while it was idle, and began again whenever it was interrupted.
  - **When the graphics chip fails** to load, in an answer, or ends the app twice, the processor answers from then on, the same question included. Settings says why and can try the chip again. If it fails only with a photo, only chats with a photo go to the processor. If the processor can't run Google's engine either, Thunai asks for the form of Gemma that llama.cpp runs.
  - **Asks Android for full speed** while an answer is written (its performance hints).
  - **Reads photos** from the camera and the gallery with the same Gemma 4. The part that looks at photos works on the processor and is loaded with the first photo. Photos are kept as small copies in the app and go with their chat.
  - Other phones don't use any of this. The code is `llm/Tensor.kt`, `llm/Way.kt`, `llm/Lite.kt` and `WayTrial.kt`.
- **Answers from your notes:** add text files, logs, code or PDFs (datasheets). The app splits them into parts and keeps a search index on the phone. For each question, the best matching parts are given to the model, and the answer says which file it used.
- **Knows what the phone knows:** a question that can need it carries the phone's date and time, so the model doesn't make them up. Questions about the battery, storage, memory, internet connection, phone model, language or next alarm carry those too. All of it stays on the phone.
- **Opens apps:** say or type "open YouTube". This doesn't use the model. If the name could mean several apps, or was only half understood, Thunai asks. The list of your apps stays on the phone.
- **Sets alarms and timers:** "set an alarm for 6 AM", "wake me up every weekday at 6:30 AM to go for a walk", "set a timer for 10 minutes", or the same in Tamil ("காலை 6 மணிக்கு அலாரம் வை"), typed or spoken. They go into the phone's own Clock app, which rings them. If the time isn't clear ("6"), Thunai asks: morning or evening? It says exactly what was set, and "set" only when Android shows the alarm. Android's Clock app takes a single alarm only for the next 24 hours, so for a later day Thunai offers a reminder in the calendar. Changing and stopping them is done in the Clock app. No model is needed.
- **Adds tasks and reminders:** "remind me to call the bank tomorrow at 5 PM", "add a task to buy milk on Monday", or "நாளை காலை 9 மணிக்கு பால் வாங்க நினைவூட்டு". They go into the phone's Google calendar, and the calendar app reminds you at the time. Android asks for the calendar the first time. If no Google calendar is on the phone, Thunai adds nothing, says so and offers to open Google Calendar: being signed in to Google isn't enough. In the Google Calendar app, "Share Google Calendar data with other apps" (Settings, General) must be on, and Calendar sync for the account. A task in a Google calendar goes to your Google account when the phone syncs, like anything else in it.
- **Looks up small things** when the phone is online, so that a small model can answer them too: "who is…", news, the weather in a town, and money rates. See "What is sent". It can be switched off in Settings, and without internet nothing changes.
- **Voice, offline:** answers are read aloud while the model is still writing, starting with the first few words, by the phone's own voice, in English and Tamil. See "The voice". To speak your questions, tap the microphone; the words show while you speak, and it stops when you pause. Parakeet 110M (108 MB), run by [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx), turns speech into text, in English.
- **Live voice chat:** tap the robot next to the microphone and just talk. It listens, answers aloud while it writes, then listens again, hands-free, until you end it. The screen stays on for that time. A small robot shows whether it listens, thinks or speaks. Tap it to cut in.
- **Tamil in the live chat:** speak Tamil, English or both, and Thunai answers in the same language. It hears which one you speak; the button next to End goes round Auto, தமிழ் and English. The Tamil part is a download of its own (502 MB), offered there and in Settings › Speech to text. The time, the date and opening an app work in Tamil without the model. Live prices, weather and news can so far only be asked for in English, and Thunai says so instead of making a number up.
- **Past chats** are kept on the phone, in the side panel.
- **Updates itself** from this project's GitHub releases. Android asks before it installs.

Chats, notes and voice never leave the phone. A task that you ask for goes into your calendar, which your phone may sync with Google.

## What is sent

If you pick a Tamil voice marked "Needs internet" (see "The voice"), the Tamil it reads aloud goes to its maker. Nothing else about voices is sent.

With "Look up small things online" on, and only for a question that `web/WebQuestion.kt` finds fit for it, these words are sent, over HTTPS and without an account or key:

| Question | Goes to | What is sent |
|---|---|---|
| Facts ("who invented the transistor") | Wikipedia | the question's search words |
| News, or facts that change | Google News (and Wikipedia) | the question's search words |
| Weather | Open-Meteo | the town's name, then its position. Never the phone's own location. |
| Gold and silver | Bhavflow (Yahoo Finance if it doesn't answer) | the city's name. Without one, Chennai is asked for. |
| Prices of shares, indices, oil and Bitcoin | Yahoo Finance | the index or the company's name or symbol. This is the feed behind its website, without an official promise that it stays, and for personal use. |
| A company's numbers (P/E ratio, fundamentals) | Screener.in | the company's symbol. Its page is read as in a browser, for personal use. |
| A mutual fund's NAV | MFapi.in | the fund's name |
| Rates and events of the day (repo rate, IPOs, top gainers) | Google News | the search words. The headlines are shown as they are, without a model. |
| Money rates | Frankfurter | the two currencies, not the amount |

The services also see the phone's internet address, as every website does. Never sent: earlier messages, notes, voice, anything longer than 160 characters or with line breaks, code, links, e-mail addresses or long numbers, and questions with "my", "this" or board work in them, unless they start with "search for". Questions about a text you pasted or about an earlier message are not looked up either. Each answer shows what was sent, and names a source only if the answer came from it.

Models and updates come from Hugging Face and GitHub.

## Gold, shares and other money questions

No number in these answers comes from a model, and each has its time.

- **Gold and silver** (`web/GoldRate.kt`): the rate that the city's association of jewellers has on its board today, as [Bhavflow](https://bhavflow.com) shows it, for the carat, weight and city that were asked for. Chennai's jewellers publish 22 and 18 carat; 24 carat is worked out from 22, and the answer says so. A city without a rate of its own gets Bhavflow's rate for all of India (open data, CC BY 4.0). Only when neither answers is the world price given, and called that: it is lower, because it is without Indian duty.
- **Companies** (`web/Stocks.kt` for the questions, `web/StockData.kt` for the answers): price and chart from Yahoo Finance, everything else from the company's public page at Screener.in. "Usual P/E" is an estimate: each week's price of five years by the profit per share of the last full year at that time, and of these the middle one. The checks are common rules of thumb (return on equity and capital from 15%, growth from 10% a year, debt up to half of the owners' money, interest covered 3 times), not advice.
- **Names:** `web/Companies.kt` lists more than 200 companies by the names people say, so that "ITC current price" is understood without the word "share". Others are found when "share" or "stock" is said. Add a line there for more. "Tata Motors" gives both companies that it became in 2025. The microphone writes "I2C" for "ITC"; with a word like "share price" next to it, ITC is meant.
- **Not used:** the NSE's own website, because its terms forbid reading it automatically, and Google Finance, which shows an app only a page that checks for a browser.

The self-test asks four more questions about these.

## The voice

Answers are read by the phone's own text-to-speech, in English and Tamil, with voices that work offline (`voice/PhoneVoice.kt`). Each sentence is read in its language. A sentence with any Tamil in it goes to the Tamil voice, which also reads English words. Settings › Voice lists every Tamil voice of the phone with a Play button; the one picked there reads Tamil in Thunai, whatever the phone's own setting says. Without a pick, a woman's voice speaks. Android doesn't tell who is speaking, so that comes from the names of Google's voices and, for any other voice, from how high it sounds (`voice/TamilVoices.kt`). A voice marked "Needs internet" sends the Tamil it reads to its maker; without internet, the voice on the phone reads. If the Tamil voice isn't on the phone, Thunai says so and opens Android's screen for downloading it. The voices of earlier versions (Piper and Kokoro) are deleted from the phone at the first start.

`voice/SpokenText.kt` prepares the text: units become words ("50 ms", "100 MHz"), code is not read out, and no other word is left out. Names from U-Boot are said without their signs (`${kernel_addr_r}` is "kernel address r"), and the dash of an option is said ("i2cdetect dash l"). Under an answer that was read aloud stands how long it took until the first word was heard.

## The live chat in other apps

Leave Thunai, or tap the button on the right in the live chat, and the chat goes on. A small robot floats over the other app: tap it to come back, tap the red button to end the chat, or push it aside. Android hides it over its own settings, and asks once whether Thunai may show over other apps; without that, the chat goes on with its notification alone, which has an End button too. The microphone is on only from the live chat's beginning to its end. While another app plays a video, music or a game through the loudspeaker, or during a phone call, Thunai pauses instead of answering that. After 10 minutes without a word behind another app, the chat ends. See `TalkService.kt` and `ui/Bubble.kt`.

## Sums

Percentages, totals, differences and averages are worked out in code (`maths/Sums.kt`), never by a model. When the numbers are in a text, the model only copies them into a calculation. It counts only if all its numbers are in the text, and the answer shows it: "6%. That is 12 ÷ 200 × 100."

## Self-test

Settings › Models › Run self-test asks 60 fixed questions through the same code as the chat and writes a report: question, expected answer, answer, online source, seconds to the first word, words per second, the text for the voice, and errors. The voice makes the sound of each sentence without playing it. No app is opened, nothing is set or added, and chats and notes are left out. The report is a text file on the phone, which goes out only when you share it. The questions are in `SelfTest.kt`.

Three questions test hearing: the phone's voice says a sentence into a file, and the app listens to that. They need the Tamil download and the phone's Tamil voice, so they only run on a real phone, and the report says when they were left out. The microphone and a noisy room aren't tested by them. The report also says how much memory was free for the Tamil part.

## The command list

`app/src/main/assets/commands.tsv` holds 259 commands for Linux, U-Boot and GDB (programs, core dumps, threads, a board with gdbserver, the kernel with KGDB, JTAG with OpenOCD). `commands/CommandList.kt` looks there first when a question is about one of these, which takes less than a millisecond. The model gets the one to three commands that fit and explains them, and the answer names them under it. To join a running program it gives `gdb -p`, and gdbserver only when the question speaks of a board or another machine: with both, Gemma took the wrong one. When nothing fits, the model answers alone, as before.

**To add a command**, add one line with five fields and a tab between them:

```
group	command	what it does	other words people ask with	source
linux	i2cdetect -l	Lists the I2C buses of the board, with the number and name of each.	i2c buses adapters show available	i2cdetect(8)
```

The group is `linux`, `uboot` or `gdb`. Commands of the same worth are taken in the order of the file. Then add a question for it to `app/src/test/resources/commands.tsv`, with the command that must come first; the test says if a question finds something else.

Every entry was checked against the manual page, the kernel or U-Boot documentation, the source, or the tool's own help. The model can still explain a command wrongly, and a command can differ in an older version of a tool.

## Which model answers

1. Plain rules (`phone/AppNames.kt`, `phone/PhoneFacts.kt`, `web/WebQuestion.kt`) do apps, time, date, weather and prices without a model.
2. `route/Route.kt` looks whether the request can be a correction or rewording of one short sentence. If not, Gemma answers at once.
3. If it can, LFM2.5 replies with one label, SIMPLE or COMPLEX. Only a clear SIMPLE is answered by LFM2.5.

Step 2 is needed because LFM2.5 350M can't sort requests by itself. Eight different instructions were measured on 95 daily requests. The one in use says SIMPLE to all 40 simple requests, but also to 53 of the 55 hard ones; the others lost simple ones or were no better.

`app/src/test/resources/routes.tsv` holds 184 daily questions with where they belong. The phone test sends them through all three steps. In doubt a request goes to Gemma: it can do the small ones too, only slower.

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

### Tamil

[SraVaani 1.5](https://huggingface.co/ARTPARK-IISc/SraVaani-1.5) by ARTPARK at IISc (MIT), in an [8-bit form for sherpa-onnx](https://huggingface.co/SumanthBolle/SraVaani-1.5-sherpa-onnx-int8), hears the Tamil in the live chat (`voice/Tamil.kt`). It writes Tamil in Tamil letters and the English words in between in English letters, so its text also tells the language. Measured on an ARM server with two threads, on 420 Tamil recordings: read sentences ([FLEURS](https://huggingface.co/datasets/google/fleurs)) and spoken questions, some of them with noise ([SVQ](https://huggingface.co/datasets/google/mseb_svq)):

| | read, words / letters wrong | questions | noisy questions | work for 1 s of speech | size |
|---|---|---|---|---|---|
| **SraVaani 1.5, blank penalty 2** | 27.2 / 11.5% | 28.6 / 10.7% | 28.5 / 7.5% | 0.08 s | 502 MB |
| SraVaani 1.5 as it comes | 32.9 / 16.3% | 27.4 / 11.5% | 29.2 / 10.2% | 0.08 s | 502 MB |
| IndicConformer (Tamil letters only, also for English words) | 29.3 / 11.8% | 25.7 / 9.5% | 33.8 / 13.5% | 0.11 s | 138 MB |
| Whisper small | 72 to 83% of the words wrong | | | 0.4 s | |

Many of the "wrong" words are only written differently: Tamil joins words, and an English word can stand in either letters. What it really gets wrong most are years and long numbers. As the app uses it, with the first seconds and the end, it told the language right in 268 of 270 Tamil questions and in all 270 English ones; more than a third of the Tamil ones showed English words for about a second first. English still goes to Parakeet, which gets more of it right (15 to 18% of the words wrong, against 22 to 23%) and is four times as fast; that is why both are used.

Memory: as it comes, ONNX Runtime copies the model's 475 MB of weights and lays them out anew. `voice/SlimModel.kt` therefore writes a small file next to the model (3.4 MB, once) that only says where the weights stand in it, and they are read from there. Next to Gemma on the graphics chip there may be little memory left, so there are two ways to load it (`TamilRoom`), by what Android has free. Own memory of the process on an ARM server, with four threads:

| | loaded | during 5 s of speech | during 28 s | work for 5 s |
|---|---|---|---|---|
| as it comes, used until 1.0.127 | 710 MB | 811 MB | 1,301 MB, and kept | 0.27 s |
| **Quick**, with 1.2 GB or more free | 433 MB | 503 MB | about 700 MB | 0.27 s |
| **Small**, with less | 72 MB | 163 MB | 337 MB | 0.36 s |

Small leaves the weights in the file, where Android can take their pages back and read them again; that costs time when it happens. Its words were the same as before in all of 150 Tamil and 50 English recordings. How much is free on a phone next to Gemma differs; the self-test's report says it.

## Limits

A model this small is good for everyday questions, short writing and explanations, but it makes mistakes on difficult subjects and can invent details. Check what matters, above all about health, money and law. It is most reliable when it answers from your own notes. It can't read scanned PDFs or pictures.

## Building

GitHub Actions builds the APK on every push (`.github/workflows/build.yml`). Builds of `main` are published as releases, signed with a permanent key that is locked with the `KEYSTORE_PASSWORD` secret (at least 16 characters). Other builds also run on a test Android 11 phone with real models. Their APK, "Thunai test" with the number of the pull request, installs beside the released app and has its own chats and models. On a Pixel 9 it has a speed test under Settings › App updates, which starts only when it is asked for. It compares every way to answer, and says on which cores and at which clock the phone really worked.

## Licences

llama.cpp (MIT), Shaderc, glslang and SPIRV-Tools (Apache-2.0, BSD and others), Gemma 4 E2B by Google (Apache-2.0), LFM2.5 350M by Liquid AI (LFM Open License 1.0), sherpa-onnx (Apache-2.0), Parakeet 110M by NVIDIA and Suno (CC-BY-4.0), SraVaani 1.5 by ARTPARK at IISc (MIT), a test recording from FLEURS by Google (CC-BY-4.0), Silero VAD (MIT), Whisper (MIT), PdfBox-Android (Apache-2.0), Apache Commons Compress (Apache-2.0).
