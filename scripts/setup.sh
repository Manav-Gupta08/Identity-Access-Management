#!/bin/sh
# Writes the local configuration from .env.example, with random secrets. Never overwrites it.
# usage: setup.sh [absolute path of the file to write]
set -eu

cd "$(dirname "$0")/.."
example=.env.example
target=${1:-${example%.example}}

if [ -e "$target" ]; then
  echo "A local configuration already exists; leaving it unchanged."
  exit 0
fi

umask 077
draft=$(mktemp "$target.XXXXXX")
trap 'rm -f "$draft"' EXIT

while IFS= read -r line || [ -n "$line" ]; do
  case $line in
    *_KEY=generate) line="${line%generate}$(openssl rand -base64 32)" ;;
    *=generate) line="${line%generate}$(openssl rand -hex 24)" ;;
  esac
  printf '%s\n' "$line"
done < "$example" > "$draft"

mv "$draft" "$target"
trap - EXIT
echo "Wrote the local configuration with new random secrets."
echo "Next: docker compose up --build --wait"
