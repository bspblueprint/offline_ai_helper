import re
def norm(s): return re.sub(r"\s+"," ",re.sub(r"[^a-z0-9 ]"," ",s.lower().replace("'",""))).strip()
