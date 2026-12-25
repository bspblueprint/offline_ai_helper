m=$1; curl -fsSL https://github.com/ggml-org/llama.cpp/archive/refs/tags/b13663.tar.gz | tar xz; cd llama.cpp-b13663
export CC=clang CXX=clang++
one() { cmake -B b -DCMAKE_BUILD_TYPE=Release -DGGML_NATIVE=OFF -DBUILD_SHARED_LIBS=ON -DGGML_CPU_ARM_ARCH=$2 -DGGML_OPENMP=OFF -DGGML_LLAMAFILE=OFF -DGGML_CPU_KLEIDIAI=$3 -DLLAMA_OPENSSL=OFF >/dev/null 2>&1; cmake --build b -j4 --target llama-bench llama-server >/tmp/bl 2>&1 || grep -i error /tmp/bl | head -5; mkdir -p run-$1; cp -a b/bin/. run-$1/; }
one old armv8-a OFF; one dot armv8.2-a+dotprod+fp16 ON; one i8mm armv8.6-a+dotprod+fp16+i8mm ON
curl -fsSL --retry 3 -o m.gguf https://huggingface.co/$2 && echo "FILE $m $(stat -c %s m.gguf)"
for r in 1 2; do for v in "old 2" "dot 2" "i8mm 4"; do set -- $v; LD_LIBRARY_PATH=run-$1 run-$1/llama-bench -m m.gguf -r 3 -o jsonl -t $2 -p 40 -n 24 2>/dev/null | python3 -c "
import json,sys
print('BENCH $m $1 t$2',*[('read' if r['n_prompt'] else 'write')+' %.1f'%r['avg_ts'] for r in map(json.loads,sys.stdin)])"; done; done
LD_LIBRARY_PATH=run-i8mm run-i8mm/llama-server -m m.gguf -t 4 -c 4096 -np 1 --jinja --port 8081 --reasoning-budget 0 >s.log 2>&1 &
timeout 180 bash -c 'until curl -sf http://127.0.0.1:8081/health >/dev/null; do sleep 1; done'; python3 ../tmp-lab/ask.py $m
