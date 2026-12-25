python3 -m venv v; . v/bin/activate; pip install -q huggingface_hub sherpa-onnx==2.0.4 numpy soundfile soxr jiwer pyarrow pandas
python rule.py $1 0 & python rule.py $1 1 & wait
