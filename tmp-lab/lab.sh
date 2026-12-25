curl -fsSL https://github.com/ggml-org/llama.cpp/archive/refs/tags/b13663.tar.gz | tar xz; cd llama.cpp-b13663
export CC=clang CXX=clang++
one() { cmake -B b -DCMAKE_BUILD_TYPE=Release -DGGML_NATIVE=OFF -DBUILD_SHARED_LIBS=ON -DGGML_CPU_ARM_ARCH=$2 -DGGML_OPENMP=OFF -DGGML_LLAMAFILE=OFF -DGGML_CPU_KLEIDIAI=ON -DLLAMA_OPENSSL=OFF >/dev/null 2>&1; cmake --build b -j4 --target llama-bench llama-perplexity llama-server >/tmp/bl 2>&1 || grep -i "error" /tmp/bl | head -5; mkdir -p run-$1; cp -a b/bin/. run-$1/; }
one plain armv8-a; one fp16 armv8.2-a+fp16; one dot armv8.2-a+dotprod+fp16; one i8mm armv8.6-a+dotprod+fp16+i8mm
H=https://huggingface.co
for r in unsloth/Qwen3.5-2B-GGUF bartowski/Qwen_Qwen3.5-2B-GGUF LiquidAI/LFM2.5-350M-GGUF ggml-org/Qwen3.5-2B-GGUF; do curl -fsSL "$H/api/models/$r/tree/main" 2>/dev/null | python3 -c "import json,sys; [print('TREE','$r',f['path'],f['size']) for f in json.load(sys.stdin) if f['path'].endswith('.gguf') and 'mmproj' not in f['path']]" 2>/dev/null; done
get() { curl -fsSL --retry 3 -o $1 $H/$2 || { rm -f $1; echo "NOFILE $2"; }; }
U=unsloth/Qwen3.5-2B-GGUF/resolve/main B=bartowski/Qwen_Qwen3.5-2B-GGUF/resolve/main
get q4km.gguf $U/Qwen3.5-2B-Q4_K_M.gguf; get q4ks.gguf $U/Qwen3.5-2B-Q4_K_S.gguf; get q40.gguf $B/Qwen_Qwen3.5-2B-Q4_0.gguf; get iq4xs.gguf $U/Qwen3.5-2B-IQ4_XS.gguf; get uq40.gguf $U/Qwen3.5-2B-Q4_0.gguf; get q3km.gguf $U/Qwen3.5-2B-Q3_K_M.gguf
get lfm.gguf LiquidAI/LFM2.5-350M-GGUF/resolve/main/LFM2.5-350M-Q4_K_M.gguf; get lfm40.gguf LiquidAI/LFM2.5-350M-GGUF/resolve/main/LFM2.5-350M-Q4_0.gguf
get gem.gguf unsloth/gemma-4-E2B-it-qat-GGUF/resolve/main/gemma-4-E2B-it-qat-UD-Q4_K_XL.gguf
ls -l *.gguf
bench() { v=$1; m=$2; shift 2; LD_LIBRARY_PATH=run-$v timeout 600 run-$v/llama-bench -m $m.gguf -r 3 -o jsonl "$@" 2>/tmp/e | python3 -c "
import json,sys
for l in sys.stdin:
    if not l.startswith('{'): continue
    r=json.loads(l); print('BENCH','$v','$m','t%d'%r['n_threads'],'ub%d'%r['n_ubatch'],'poll%d'%r['poll'],'ctk',r['type_k'],'fa',r.get('flash_attn'),('read%d'%r['n_prompt'] if r['n_prompt'] else 'write'),'%.1f'%r['avg_ts'],'+-%.1f'%r['stddev_ts'])"; }
echo "== quant"; for round in 1 2; do for v in plain fp16 dot i8mm; do for m in q4km q4ks q40 uq40 iq4xs q3km lfm lfm40; do [ -f $m.gguf ] && bench $v $m -t 4 -p 64 -n 24; done; done; done
echo "== batch"; for v in plain i8mm; do for m in q4km gem lfm; do bench $v $m -t 2 -p 40,160 -n 0 -b 512 -ub 16,32,64,128,512; done; done
echo "== poll"; for m in q4km gem; do bench i8mm $m -t 4 -p 40 -n 24 --poll 0,50,100; bench i8mm $m -t 2 -p 40 -n 24 --poll 0,50,100; done
echo "== threads"; for m in q4km gem; do bench i8mm $m -t 1,2,3,4 -p 40 -n 24; done
echo "== cache"; for m in q4km gem; do bench i8mm $m -t 4 -p 40 -n 24 -ctk f16 -ctv f16 -fa 0,1; bench i8mm $m -t 4 -p 40 -n 24 -ctk q8_0 -ctv q8_0 -fa 1; done
cat docs/build.md docs/android.md README.md | head -c 60000 > text.txt
for m in q4km q4ks q40 uq40 iq4xs q3km; do [ -f $m.gguf ] && LD_LIBRARY_PATH=run-i8mm run-i8mm/llama-perplexity -m $m.gguf -f text.txt -t 4 -c 512 --chunks 16 2>&1 | grep -iE "final estimate" | sed "s/^/PPL $m /"; done
true
