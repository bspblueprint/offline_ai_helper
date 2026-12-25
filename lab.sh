python3 -m venv v; . v/bin/activate; pip install -q huggingface_hub sherpa-onnx==2.0.4 numpy soundfile soxr jiwer pyarrow pandas
python bench.py $1 2>&1 | grep -v -E "Creating a resampler|sample_rate|^$"
