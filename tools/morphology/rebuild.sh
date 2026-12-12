#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
output="$(realpath ../../app/src/main/resources/morphology)"
source_dir="$PWD"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cd "$work"

lists=https://raw.githubusercontent.com/michmech/lemmatization-lists/943c9d5f04ed714d9a76970fdb00437e94bb9afb
maven=https://repo.maven.apache.org/maven2
for language in en es; do
    curl -fsSL "$lists/lemmatization-$language.txt" -o "$language.txt"
done
for artifact in morfologik-fsa morfologik-fsa-builders morfologik-stemming; do
    curl -fsSLO "$maven/org/carrot2/$artifact/2.2.0/$artifact-2.2.0.jar"
done
curl -fsSLO "$maven/com/carrotsearch/hppc/0.10.0/hppc-0.10.0.jar"
sha256sum -c "$source_dir/checksums.txt"
java -cp '*' "$source_dir/CompileLemmas.java" "$output" en es
