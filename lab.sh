python3 -m venv v; . v/bin/activate; pip install -q huggingface_hub sherpa-onnx==2.0.4 numpy soundfile soxr jiwer pyarrow pandas
case $1 in
llm-*) git clone -q --depth 1 https://github.com/ggml-org/llama.cpp && cmake -S llama.cpp -B b -DLLAMA_CURL=OFF -DCMAKE_BUILD_TYPE=Release >/dev/null && cmake --build b -j4 --target llama-server 2>&1 | tail -2
 curl -fsSL -o g.gguf https://huggingface.co/unsloth/gemma-4-E2B-it-qat-GGUF/resolve/main/gemma-4-E2B-it-qat-UD-Q4_K_XL.gguf
 ./b/bin/llama-server -m g.gguf -c 4096 -t 4 --port 8099 --jinja >srv.log 2>&1 &
 for i in $(seq 90); do curl -fs localhost:8099/health >/dev/null && break; sleep 2; done
 python llm.py ${1#llm-}; tail -5 srv.log;;
*) python bench2.py $1 2>&1 | grep -v -E "Creating a resampler|sample_rate|^$";;
esac
