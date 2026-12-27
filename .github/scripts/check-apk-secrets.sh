#!/usr/bin/env bash
# APK の中に、API キーや秘密鍵らしい文字と、鍵のファイルがないかを確かめる。あれば失敗する。
set -euo pipefail

apk=$1
dir=$(mktemp -d)
trap 'rm -rf "$dir"' EXIT
unzip -q "$apk" -d "$dir"

# 順に、Anthropic、Google、GitHub、AWS、秘密鍵
secrets='sk-ant-[A-Za-z0-9_-]{20,}|AIza[A-Za-z0-9_-]{35}|gh[pousr]_[A-Za-z0-9]{36}|github_pat_[A-Za-z0-9_]{40,}|AKIA[A-Z0-9]{16}|-----BEGIN [A-Z ]*PRIVATE KEY-----'
# 見つけた文字そのものは、ログに出さない
found=$(LC_ALL=C grep -rlaE -e "$secrets" "$dir" || true)
files=$(find "$dir" \( -name '*.jks' -o -name '*.keystore' -o -name '*.p12' -o -name '*.pem' \
  -o -name 'keystore.properties' -o -name 'local.properties' -o -name 'google-services.json' \))
if [ -n "$found$files" ]; then
  echo "::error::APK に秘密らしいものがある。公開しない"
  printf '%s\n' "$found" "$files" | sed "s|^$dir/||"
  exit 1
fi
echo "APK に秘密らしいものはない"
