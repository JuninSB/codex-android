#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
# Keep the published package, LICENSE and notices intact. No npm lifecycle scripts.
version=2.2.25
digest=6bc94efbaf7350334d495f6704d8f6309c4915d3a63914e2055c93ccd2ade8b1dff02ebf63720bb92a3b78a34767878d4ebc93086712515476fe37339a95e68c
cache=".build/runtime/context-mode-$version.tgz"
mkdir -p .build/runtime build/runtime/assets
if [[ ! -s "$cache" ]]; then
    curl -fLsS --retry 2 "https://registry.npmjs.org/context-mode/-/context-mode-$version.tgz" -o "$cache.part"
    echo "$digest  $cache.part" | sha512sum --check
    mv "$cache.part" "$cache"
fi
echo "$digest  $cache" | sha512sum --check
cp "$cache" build/runtime/assets/context-mode.tgz
