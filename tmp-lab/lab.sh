set -x
lscpu | grep -iE "model name|^cpu\(s\)|flags"
curl -fsSL https://github.com/ggml-org/llama.cpp/archive/refs/tags/b13663.tar.gz | tar xz; cd llama.cpp-b13663
export CC=clang CXX=clang++; clang --version | head -1
one() { # name arch kleidi
  cmake -B b -DCMAKE_BUILD_TYPE=Release -DGGML_NATIVE=OFF -DBUILD_SHARED_LIBS=ON -DGGML_CPU_ARM_ARCH=$2 -DGGML_OPENMP=OFF -DGGML_LLAMAFILE=OFF -DGGML_CPU_KLEIDIAI=$3 -DLLAMA_OPENSSL=OFF >/dev/null 2>/tmp/cm || tail -5 /tmp/cm
  cmake --build b -j4 --target llama-bench llama-server >/tmp/bl 2>&1 || grep -iE "error" /tmp/bl | head -5
  mkdir -p run-$1-$3; cp -a b/bin/. run-$1-$3/
}
set +x
for k in ON OFF; do
  one plain armv8-a $k; one dotprod armv8.2-a+dotprod $k; one dotfp16 armv8.2-a+dotprod+fp16 $k; one i8mm armv8.6-a+dotprod+fp16+i8mm $k; one v9 armv9-a+dotprod+fp16+i8mm+sve2 $k
done
H=https://huggingface.co
get() { curl -fsSL --retry 3 -o $1 $2; echo "FILE $1 $(stat -c %s $1) $(sha256sum $1 | cut -c1-64)"; }
get lfm.gguf $H/LiquidAI/LFM2.5-350M-GGUF/resolve/main/LFM2.5-350M-Q4_K_M.gguf
get qwen.gguf $H/unsloth/Qwen3.5-2B-GGUF/resolve/main/Qwen3.5-2B-Q4_K_M.gguf
get gemma-mobile.gguf $H/unsloth/gemma-4-E2B-it-qat-mobile-GGUF/resolve/main/gemma-4-E2B-it-qat-UD-Q2_K_XL.gguf
F=$(curl -fsSL $H/api/models/google/gemma-4-E2B-it-qat-q4_0-gguf | python3 -c "import json,sys; d=json.load(sys.stdin); print('LIC',d.get('cardData',{}).get('license'),d.get('gated'),file=sys.stderr); print([s['rfilename'] for s in d['siblings'] if s['rfilename'].endswith('.gguf') and 'mmproj' not in s['rfilename'] and 'assistant' not in s['rfilename']][0])")
get gemma-q4.gguf $H/google/gemma-4-E2B-it-qat-q4_0-gguf/resolve/main/$F
curl -fsSL $H/api/models/unsloth/gemma-4-E2B-it-qat-mobile-GGUF | python3 -c "import json,sys; d=json.load(sys.stdin); print('LIC2',d.get('cardData',{}).get('license'),d.get('cardData',{}).get('license_link'),d.get('gated'),d.get('sha'))"
set +x
for v in plain dotprod dotfp16 i8mm v9; do for k in ON OFF; do
  d=run-$v-$k
  for m in lfm qwen gemma-mobile gemma-q4; do
    LD_LIBRARY_PATH=$d timeout 400 $d/llama-bench -m $m.gguf -t 2,4 -p 64 -n 24 -r 3 -o jsonl 2>/tmp/err >/tmp/out; python3 -c "
import json
for l in open('/tmp/out'):
    if l.startswith('{'):
        r=json.loads(l); print('BENCH','kleidi=$k','$v','$m','t%d'%r['n_threads'],'read' if r['n_prompt'] else 'write','%.1f'%r['avg_ts'],'+-%.1f'%r['stddev_ts'])"; [ -s /tmp/out ] || tail -3 /tmp/err
  done
done; done
for m in qwen gemma-mobile gemma-q4; do
  LD_LIBRARY_PATH=run-v9-ON run-v9-ON/llama-server -m $m.gguf -t 4 -c 4096 -np 1 --jinja --port 8081 --reasoning-budget 0 >s-$m.log 2>&1 & pid=$!
  timeout 180 bash -c 'until curl -sf http://127.0.0.1:8081/health >/dev/null; do sleep 1; done'
  python3 ../tmp-lab/ask.py $m
  grep -E "VmRSS|RssAnon|RssFile" /proc/$pid/status | tr '\n' ' ' | sed "s/^/MEM $m /"; echo
  kill $pid; wait $pid 2>/dev/null; grep -iE " E |error|unsupported" s-$m.log | head -5
done
true
