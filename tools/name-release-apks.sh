#!/usr/bin/env bash
# Copy flavor APKs to the published asset names next to the Gradle outputs.
# Safe to re-run. Wear APKs keep their Gradle names; this also adds the published names.
set -euo pipefail
root=$(git rev-parse --show-toplevel 2>/dev/null || pwd)
cd "$root"

copy() {
  local src=$1 dest=$2
  if [[ -f $src ]]; then
    cp -f "$src" "$dest"
    echo "wrote $dest"
  else
    echo "skip (missing): $src" >&2
  fi
}

name_dir() {
  local dir=$1
  local name=$2
  if [[ -f $dir/$name ]]; then
    echo "already named: $dir/$name"
    return
  fi
  shopt -s nullglob
  local found=("$dir"/*.apk)
  shopt -u nullglob
  if [[ ${#found[@]} -eq 0 ]]; then
    echo "skip (no apk): $dir" >&2
    return
  fi
  local f
  for f in "${found[@]}"; do
    local base
    base=$(basename "$f")
    if [[ $base != truenas-companion-*.apk ]]; then
      copy "$f" "$dir/$name"
      return
    fi
  done
  echo "skip (only already-named apks): $dir" >&2
}

name_dir app/build/outputs/apk/full/release truenas-companion-release.apk
name_dir app/build/outputs/apk/full/debug truenas-companion-debug.apk
name_dir app/build/outputs/apk/fdroid/release truenas-companion-fdroid.apk
name_dir app/build/outputs/apk/fdroid/debug truenas-companion-fdroid-debug.apk

if [[ -f wear/build/outputs/apk/release/wear-release.apk && ! -f wear/build/outputs/apk/release/truenas-companion-wear-release.apk ]]; then
  copy wear/build/outputs/apk/release/wear-release.apk wear/build/outputs/apk/release/truenas-companion-wear-release.apk
fi
if [[ -f wear/build/outputs/apk/debug/wear-debug.apk && ! -f wear/build/outputs/apk/debug/truenas-companion-wear-debug.apk ]]; then
  copy wear/build/outputs/apk/debug/wear-debug.apk wear/build/outputs/apk/debug/truenas-companion-wear-debug.apk
fi
