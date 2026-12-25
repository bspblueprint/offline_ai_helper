set -x
lscpu | grep -iE "model name|^cpu\(s\)|flags"
curl -fsSL https://github.com/ggml-org/llama.cpp/archive/refs/tags/b13663.tar.gz | tar xz; cd llama.cpp-b13663
for k in ON OFF; do
  cmake -B b$k -DCMAKE_BUILD_TYPE=Release -DGGML_NATIVE=OFF -DGGML_BACKEND_DL=ON -DGGML_CPU_ALL_VARIANTS=ON -DGGML_OPENMP=OFF -DGGML_LLAMAFILE=OFF -DGGML_CPU_KLEIDIAI=$k -DLLAMA_OPENSSL=OFF >/dev/null
  cmake --build b$k -j4 --target llama-bench llama-server ggml-cpu >/dev/null 2>&1; cmake --build b$k -j4 >/dev/null 2>&1; ls b$k/bin | grep -E "libggml-cpu|llama-bench|llama-server"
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
# one CPU build at a time, as phones of different ages would load it
for k in ON OFF; do for v in armv8.0_1 armv8.2_1 armv8.2_2 armv8.6_1 armv9.2_1; do
  d=run-$k-$v; mkdir -p $d; cp -a b$k/bin/llama-bench b$k/bin/*.so* $d/ 2>/dev/null; ls $d | grep libggml-cpu | grep -v "libggml-cpu-$v.so\|libggml-cpu-.*$v" | sed "s#^#$d/#" | xargs -r rm -f
  [ -n "$(ls $d | grep "cpu.*$v")" ] || { echo "no $v"; continue; }
  for m in lfm qwen gemma-mobile gemma-q4; do
    LD_LIBRARY_PATH=$d timeout 400 $d/llama-bench -m $m.gguf -t 2,4 -p 64 -n 24 -r 3 -o jsonl 2>/tmp/err | python3 -c "
import json,sys
for l in sys.stdin:
    if l.startswith('{'):
        r=json.loads(l); print('BENCH','kleidi=$k','$v','$m','t%d'%r['n_threads'],'read' if r['n_prompt'] else 'write','%.1f'%r['avg_ts'],'+-%.1f'%r['stddev_ts'])" || tail -3 /tmp/err
  done
done; done
for m in qwen gemma-mobile gemma-q4; do
  bON/bin/llama-server -m $m.gguf -t 4 -c 4096 -np 1 --jinja --port 8081 --reasoning-budget 0 >s-$m.log 2>&1 & pid=$!
  timeout 180 bash -c 'until curl -sf http://127.0.0.1:8081/health >/dev/null; do sleep 1; done'
  python3 ../tmp-lab/ask.py $m
  grep -E "VmRSS|RssAnon|RssFile" /proc/$pid/status | tr '\n' ' ' | sed "s/^/MEM $m /"; echo
  kill $pid; wait $pid 2>/dev/null; grep -iE " E |error|unsupported" s-$m.log | head -5
done
true
