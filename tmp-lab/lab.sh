curl -fsSL https://github.com/ggml-org/llama.cpp/archive/refs/tags/b13663.tar.gz | tar xz; cd llama.cpp-b13663
export CC=clang CXX=clang++
one() { cmake -B b -DCMAKE_BUILD_TYPE=Release -DGGML_NATIVE=OFF -DBUILD_SHARED_LIBS=ON -DGGML_CPU_ARM_ARCH=$2 -DGGML_OPENMP=OFF -DGGML_LLAMAFILE=OFF -DGGML_CPU_KLEIDIAI=$3 -DLLAMA_OPENSSL=OFF >/dev/null 2>&1; cmake --build b -j4 --target llama-server >/tmp/bl 2>&1 || grep -i error /tmp/bl | head; mkdir -p run-$1; cp -a b/bin/. run-$1/; }
one plain armv8-a OFF; one i8mm armv8.6-a+dotprod+fp16+i8mm ON
H=https://huggingface.co
for r in unsloth/gemma-4-E2B-it-qat-mobile-GGUF unsloth/gemma-4-E2B-it-qat-GGUF unsloth/gemma-4-E2B-it-GGUF google/gemma-4-E2B-it-qat-q4_0-gguf; do curl -fsSL "$H/api/models/$r/tree/main" | python3 -c "import json,sys; [print('TREE','$r',f['path'],f['size']) for f in json.load(sys.stdin) if f['path'].endswith('.gguf')]"; done
curl -fsSL $H/unsloth/gemma-4-E2B-it-qat-mobile-GGUF/raw/main/README.md | grep -iE "2-bit|quality|recommend|temperature|top_p|static|accura|Q2_K_XL" | cut -c1-400 | head -20 | sed 's/^/README /'
get() { curl -fsSL --retry 3 -o $1 $2; }
get mobile.gguf $H/unsloth/gemma-4-E2B-it-qat-mobile-GGUF/resolve/main/gemma-4-E2B-it-qat-UD-Q2_K_XL.gguf
get q4.gguf $H/google/gemma-4-E2B-it-qat-q4_0-gguf/resolve/main/gemma-4-E2B_q4_0-it.gguf
F=$(curl -fsSL "$H/api/models/unsloth/gemma-4-E2B-it-qat-GGUF/tree/main" | python3 -c "import json,sys; f=[(x['size'],x['path']) for x in json.load(sys.stdin) if x['path'].endswith('.gguf') and 'mmproj' not in x['path'] and 'mtp' not in x['path'].lower()]; print(min(f)[1])"); echo "SMALLEST $F"
get usq4.gguf $H/unsloth/gemma-4-E2B-it-qat-GGUF/resolve/main/$F
get qwen.gguf $H/unsloth/Qwen3.5-2B-GGUF/resolve/main/Qwen3.5-2B-Q4_K_M.gguf
run() { # build model label mode
  LD_LIBRARY_PATH=run-$1 run-$1/llama-server -m $2.gguf -t 4 -c 4096 -np 1 --jinja --port 8081 --reasoning-budget 0 >s.log 2>&1 & pid=$!
  timeout 180 bash -c 'until curl -sf http://127.0.0.1:8081/health >/dev/null; do sleep 1; done'
  python3 ../tmp-lab/ask.py "$1/$2" $3; kill $pid; wait $pid 2>/dev/null
}
run plain mobile app0; run i8mm mobile app0; run i8mm mobile none; run i8mm mobile card
run i8mm usq4 app0; run i8mm q4 app0; run i8mm q4 none; run i8mm qwen app0; run i8mm usq4 none
true
