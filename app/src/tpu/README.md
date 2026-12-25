# The test of the TPU

Test APKs open with a test of the Pixel 9's TPU (Tensor G4), in this folder. Releases have none of it. It runs Gemma 3 1B, compiled for that chip, through Google's own service on the phone, compares it with Gemma 4 E2B on the processor (speed, memory, battery, warmth, and the answers side by side) and makes a report to share. When the TPU doesn't start or stops, the exact messages are in the report, and the processor answers.

- Google has no official way for apps on this chip: its kit begins with the Pixel 10. The code is [pixel-tensor-npu](https://github.com/xThr45hx-npu/pixel-tensor-npu) (MIT), which was tried by its author on a Pixel 9 Pro XL. It is copied to `cpp/g4` and works in a process of its own, so that a crash doesn't reach Thunai. It goes through the phone's library `libedgetpu_litert.so` and needs no root.
- Google's LiteRT-LM could do the same with one more library, but that library comes with terms that forbid handing on apps made with it and comparing the TPU with other devices. So it isn't used.
- The test phones on GitHub have no TPU. There it pretends, which tests everything around the TPU but not the TPU.

The licence of the copied code is in `cpp/g4/LICENSE` and is shown in the test app. Gemma 3 1B comes under Google's Gemma terms of use, which are accepted in the test app before the download. Gemma 4 E2B is Apache-2.0.
