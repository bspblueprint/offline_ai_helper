#!/usr/bin/env bash
# Downloads sherpa-onnx, the speech library, from its own GitHub releases, and checks it is the expected file.
set -euo pipefail
cd "$(dirname "$0")/.."
f=app/libs/sherpa-onnx-2.0.4.aar
want=1a0408dd0b315e20c2f7a340476c56e5581e923f44e0dc38e9f7750640905efc
mkdir -p app/libs
if [ ! -f "$f" ] || ! echo "$want  $f" | sha256sum -c --quiet 2>/dev/null; then
  for i in 1 2 3; do curl -fsSL --retry 3 -o "$f" https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.4/sherpa-onnx-2.0.4.aar && break; sleep 20; done
fi
echo "$want  $f" | sha256sum -c
