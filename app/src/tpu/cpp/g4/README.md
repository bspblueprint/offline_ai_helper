Copied without changes from [pixel-tensor-npu](https://github.com/xThr45hx-npu/pixel-tensor-npu) by xThr45hx (MIT, see `LICENSE`), commit `3f37e6890934beaca2fe8d530db0c0f85d5f81aa` of 25 December 2026:

- `npu_g4.*`, `npu_g4_tachyon.inc`, `g4_tflite.*`, `drm/`: from `g4/`. Runs programs on the TPU of the Tensor G4. Thunai only uses the part that goes through Google's Tachyon service with the phone's own library `libedgetpu_litert.so`, which needs no root (`G4_TRANSPORT=tachyon`).
- `spm_bpe.*`, `json.*`: from `common/`. The tokenizer, and a reader for JSON.

`../tpu_chat.c` follows `models/gemma3_g4/gemma3.c` and `hf2spm.py` of the same project.
