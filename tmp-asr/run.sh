cd /home/claude/asr; W=$(ls t/*.wav | sed 's/^/.\//'); T=${T:-2}; mkdir -p r
b(){ o=$1; shift; k=$1; shift; ./bench $k $T "$@" $W > r/$o.txt 2>r/$o.err || echo "FAIL $o $(tail -2 r/$o.err)"; }
p=sherpa-onnx
d=$p-whisper-base.en; b whisper whisper $d/base.en-encoder.int8.onnx $d/base.en-decoder.int8.onnx - $d/base.en-tokens.txt
d=$p-streaming-zipformer-en-kroko-2025-08-06; b kroko online $d/encoder.onnx $d/decoder.onnx $d/joiner.onnx $d/tokens.txt
for m in 80 480; do d=$p-nemo-streaming-fast-conformer-transducer-en-${m}ms-int8; b nemo$m online $d/encoder.int8.onnx $d/decoder.int8.onnx $d/joiner.int8.onnx $d/tokens.txt; done
d=$p-streaming-zipformer-en-2023-06-26; e=epoch-99-avg-1-chunk-16-left-128; b zip online $d/encoder-$e.int8.onnx $d/decoder-$e.onnx $d/joiner-$e.int8.onnx $d/tokens.txt
for m in tiny base; do d=$p-moonshine-$m-en-quantized-2026-02-27; b moon$m moonshine $d/encoder_model.ort $d/decoder_model_merged.ort - $d/tokens.txt; done
d=$p-nemo-parakeet_tdt_ctc_110m-en-36000-int8; b parakeet110 nemo $d/model.int8.onnx - - $d/tokens.txt
