#!/usr/bin/env bash
set -euo pipefail

client_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$client_dir"

output_dir="build/web"
args=("$@")
for ((i = 0; i < ${#args[@]}; i++)); do
  case "${args[i]}" in
    --output|-o)
      ((i += 1))
      output_dir="${args[i]}"
      ;;
    --output=*) output_dir="${args[i]#--output=}" ;;
    -o?*) output_dir="${args[i]#-o}" ;;
  esac
done

./flutterw build web "$@" --no-web-resources-cdn
./dartw run tool/bundle_web_fonts.dart "$output_dir"
