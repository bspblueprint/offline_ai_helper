curl -fsSL https://github.com/ggml-org/llama.cpp/archive/refs/tags/b13663.tar.gz | tar xz; cd llama.cpp-b13663
export CC=clang CXX=clang++
one() { cmake -B b -DCMAKE_BUILD_TYPE=Release -DGGML_NATIVE=OFF -DBUILD_SHARED_LIBS=ON -DGGML_CPU_ARM_ARCH=$2 -DGGML_OPENMP=OFF -DGGML_LLAMAFILE=OFF -DGGML_CPU_KLEIDIAI=$3 -DLLAMA_OPENSSL=OFF >/dev/null 2>&1; cmake --build b -j4 --target llama-server llama-bench >/tmp/bl 2>&1 || grep -i error /tmp/bl | head; mkdir -p run-$1; cp -a b/bin/. run-$1/; }
one plain armv8-a ON; one v8 armv8.6-a+dotprod+fp16+i8mm ON; one v9 armv8.6-a+dotprod+i8mm+fp16+sve2 ON
H=https://huggingface.co
for r in unsloth/gemma-4-E2B-it-qat-mobile-GGUF unsloth/gemma-4-E2B-it-qat-GGUF unsloth/gemma-4-E2B-it-GGUF google/gemma-4-E2B-it-qat-q4_0-gguf; do curl -fsSL "$H/api/models/$r/tree/main" | python3 -c "import json,sys; [print('TREE','$r',f['path'],f['size']) for f in json.load(sys.stdin) if f['path'].endswith('.gguf')]"; done
curl -fsSL $H/unsloth/gemma-4-E2B-it-qat-mobile-GGUF/raw/main/README.md | grep -iE "2-bit|quality|recommend|temperature|top_p|static|accura|Q2_K_XL" | cut -c1-400 | head -20 | sed 's/^/README /'
get() { curl -fsSL --retry 3 -o $1 $2; }
get g26.gguf $H/unsloth/gemma-4-E2B-it-qat-GGUF/resolve/main/gemma-4-E2B-it-qat-UD-Q4_K_XL.gguf
get g33.gguf $H/google/gemma-4-E2B-it-qat-q4_0-gguf/resolve/main/gemma-4-E2B_q4_0-it.gguf
get qwen.gguf $H/unsloth/Qwen3.5-2B-GGUF/resolve/main/Qwen3.5-2B-Q4_K_M.gguf
get lfm.gguf $H/LiquidAI/LFM2.5-350M-GGUF/resolve/main/LFM2.5-350M-Q4_K_M.gguf
stat -c "FILE %n %s" *.gguf
cmake --build b -j4 --target llama-bench >/dev/null 2>&1
run() { # build model label mode
  LD_LIBRARY_PATH=run-$1 run-$1/llama-server -m $2.gguf -t 4 -c 4096 -np 1 --jinja --port 8081 --reasoning-budget 0 >s.log 2>&1 & pid=$!
  timeout 180 bash -c 'until curl -sf http://127.0.0.1:8081/health >/dev/null; do sleep 1; done'
  python3 ../tmp-lab/ask.py "$1/$2" $3; echo "MEM $2 $(grep -E "RssAnon|RssFile" /proc/$pid/status | tr -s "\n\t " " ")"; kill $pid; wait $pid 2>/dev/null
}
for round in 1 2 3; do for v in v8 v9 plain; do for m in lfm qwen g26 g33; do
  LD_LIBRARY_PATH=run-$v timeout 400 run-$v/llama-bench -m $m.gguf -t 4 -p 64 -n 24 -r 3 -o jsonl 2>/dev/null | python3 -c "
import json,sys
print('BENCH $v $m', *[('read' if r['n_prompt'] else 'write')+' %.1f'%r['avg_ts'] for r in map(json.loads,sys.stdin)])"
done; done; done
sed -i 's#kill $pid; wait#grep -E "RssAnon|RssFile" /proc/$pid/status | tr "\\n" " " | sed "s/^/MEM $2 /"; echo; kill $pid; wait#' /dev/null
run v8 g26 app0; run v8 g33 app0; run v8 qwen app0; run v8 g26 none
true
