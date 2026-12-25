set -x
python3 -m venv v; . v/bin/activate; pip install -q huggingface_hub
python - <<'P'
from huggingface_hub import HfApi
a=HfApi()
def show(r,t,pat=None,n=60):
    try:
        i=a.repo_info(r,repo_type=t,files_metadata=True)
        f=[(s.rfilename,round((s.size or 0)/1e6,1)) for s in i.siblings if not pat or any(p in s.rfilename for p in pat)]
        print("==",r,i.sha,"gated",i.gated,"files",len(f)); [print("  ",*x) for x in f[:n]]
    except Exception as e: print("==",r,"ERR",repr(e)[:300])
show("SumanthBolle/SraVaani-1.5-sherpa-onnx-int8","model")
show("ARTPARK-IISc/SraVaani-1.5","model")
show("shrirajh/parakeet-tamil-kili","model")
show("meetsync/indic-conformer-onnx-sherpa","model")
show("ai4bharat/indicconformer_stt_ta_hybrid_ctc_rnnt_large","model")
show("google/mseb_svq","dataset",["ta_in","en_in"],40); show("google/mseb_svq","dataset",None,60)
show("google/fleurs","dataset",["ta_in","en_us"])
show("espnet/yodas2","dataset",["/ta0","/ta1"],20)
show("espnet/yodas","dataset",["ta0","ta1"],20)
show("google/gemma-4-E2B-it","model")
show("litert-community/gemma-4-E2B-it-litert-lm","model")
P
