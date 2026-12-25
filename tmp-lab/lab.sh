curl -fsSL https://github.com/ggml-org/llama.cpp/archive/refs/tags/b13663.tar.gz | tar xz; cd llama.cpp-b13663
export CC=clang CXX=clang++
one() { cmake -B b -DCMAKE_BUILD_TYPE=Release -DGGML_NATIVE=OFF -DBUILD_SHARED_LIBS=ON -DGGML_CPU_ARM_ARCH=$2 -DGGML_OPENMP=OFF -DGGML_LLAMAFILE=OFF -DGGML_CPU_KLEIDIAI=$3 -DLLAMA_OPENSSL=OFF >/dev/null 2>&1; cmake --build b -j4 --target llama-bench llama-perplexity llama-server >/tmp/bl 2>&1 || grep -i "error" /tmp/bl | head -5; mkdir -p run-$1; cp -a b/bin/. run-$1/; }
one old armv8-a OFF; one oldfp16 armv8.2-a+fp16 OFF; one dot armv8.2-a+dotprod+fp16 ON; one i8mm armv8.6-a+dotprod+fp16+i8mm ON
H=https://huggingface.co
get() { curl -fsSL --retry 3 -o $1.gguf $H/$2 && echo "FILE $1 $(stat -c %s $1.gguf)" || { rm -f $1.gguf; echo "NOFILE $2"; }; }
U=unsloth/Qwen3.5-2B-GGUF/resolve/main; L=LiquidAI/LFM2.5-350M-GGUF/resolve/main
get q4km $U/Qwen3.5-2B-Q4_K_M.gguf; get uq40 $U/Qwen3.5-2B-Q4_0.gguf; get bq40 bartowski/Qwen_Qwen3.5-2B-GGUF/resolve/main/Qwen_Qwen3.5-2B-Q4_0.gguf
get lfm $L/LFM2.5-350M-Q4_K_M.gguf; get lfm40 $L/LFM2.5-350M-Q4_0.gguf; get lfmqad $L/LFM2.5-350M-QAD-Q4_0.gguf; get gem unsloth/gemma-4-E2B-it-qat-GGUF/resolve/main/gemma-4-E2B-it-qat-UD-Q4_K_XL.gguf
bench() { LD_LIBRARY_PATH=run-$1 timeout 600 run-$1/llama-bench -m $2.gguf -r 3 -o jsonl -t $3 -p 40 -n 24 2>/dev/null | python3 -c "
import json,sys
print('BENCH $1 $2 t$3',*[('read' if r['n_prompt'] else 'write')+' %.1f'%r['avg_ts'] for r in map(json.loads,sys.stdin)])"; }
for round in 1 2 3; do for m in q4km uq40 bq40 lfm lfm40 lfmqad gem; do bench old $m 2; bench oldfp16 $m 2; bench dot $m 2; bench i8mm $m 4; done; done
cat docs/*.md docs/backend/*.md | head -c 200000 > a.txt; python3 -c "
import glob,re
t=''
for f in sorted(glob.glob('/usr/share/doc/**/copyright',recursive=True))[:0]: pass
"
for m in q4km uq40 bq40 lfm lfm40 lfmqad; do LD_LIBRARY_PATH=run-i8mm run-i8mm/llama-perplexity -m $m.gguf -f a.txt -t 4 -c 512 --chunks 50 2>&1 | grep -iE "final estimate" | sed "s/^/PPL $m /"; done
run() { LD_LIBRARY_PATH=run-i8mm run-i8mm/llama-server -m $1.gguf -t 4 -c 4096 -np 1 --jinja --port 8081 --reasoning-budget 0 >s.log 2>&1 & pid=$!; timeout 180 bash -c 'until curl -sf http://127.0.0.1:8081/health >/dev/null; do sleep 1; done'; python3 ../tmp-lab/ask.py $1; kill $pid; wait $pid 2>/dev/null; }
for m in q4km uq40 bq40 lfm lfm40 lfmqad; do run $m; done
true
