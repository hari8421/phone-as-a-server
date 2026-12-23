#!/data/data/com.termux/files/usr/bin/bash
# Optional. Run inside Termux with bash. Installs nothing and never binds to Wi-Fi.
set -euo pipefail
umask 077
root="$HOME/.homeos-model"
mkdir -p "$root"
cd "$root"
model="qwen2.5-0.5b-instruct-q4_k_m.gguf"
sha="74a4da8c9fdbcd15bd1f6d01d621410d31c6fc00986f5eb687824e7b93d7a9db"
url="https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/$model"
case "${1:-start}" in
  setup)
    if [[ ! -f "$model" ]]; then
      curl -fL --proto '=https' --proto-redir '=https' --retry 2 -o "$model.part" "$url"
      printf '%s  %s\n' "$sha" "$model.part" | sha256sum -c -
      mv "$model.part" "$model"
    else
      printf '%s  %s\n' "$sha" "$model" | sha256sum -c -
    fi
    if [[ ! -s api-key ]]; then
      head -c 24 /dev/urandom | od -An -v -tx1 | tr -d ' \n' > api-key
      printf '\n' >> api-key
    fi
    echo "Setup complete. Run bash ~/model.sh key in private, then bash ~/model.sh start."
    ;;
  key)
    cat api-key
    ;;
  start)
    if [[ ! -s api-key || ! -f "$model" ]]; then echo 'Run setup first.' >&2; exit 1; fi
    if ! command -v llama-server >/dev/null; then echo 'Install the llama-cpp package or build llama-server first.' >&2; exit 1; fi
    exec llama-server --host 127.0.0.1 --port 8082 --api-key-file "$root/api-key" \
      --model "$root/$model" --alias local --ctx-size 2048 --threads 2 --parallel 1
    ;;
  *) echo 'Usage: bash model.sh setup|key|start' >&2; exit 2 ;;
esac
