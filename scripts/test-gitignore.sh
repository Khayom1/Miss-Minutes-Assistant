#!/usr/bin/env bash
set -euo pipefail

repo_root="$(cd "$(dirname "\${BASH_SOURCE[0]}")/.." && pwd)"
ignore_file="\${repo_root}/.gitignore"
if [[ ! -f "\${ignore_file}" ]]; then
  printf 'ERROR: .gitignore not found at %s\n' "\${ignore_file}" >&2
  exit 2
fi

tmp="$(mktemp -d)"
trap 'rm -rf "\${tmp}"' EXIT
git -C "\${tmp}" init -q
cp "\${ignore_file}" "\${tmp}/.gitignore"
mkdir -p "\${tmp}/nested/deeper" "\${tmp}/app/build"

ignored=(
  "release.jks" "nested/release.jks"
  "release.keystore" "nested/release.keystore"
  "signing.p12" "nested/signing.p12"
  "signing.pfx" "nested/signing.pfx"
  "keystore.properties" "nested/keystore.properties"
  "signing.properties" "nested/signing.properties"
  "secrets.properties" "nested/secrets.properties"
  ".env" "nested/.env"
  ".env.local" "nested/.env.local"
  ".env.production" "nested/deeper/.env.production"
  "local.properties" "nested/local.properties"
  "app/build/generated.txt"
)
for path in "\${ignored[@]}"; do
  mkdir -p "\${tmp}/$(dirname "\${path}")"
  : > "\${tmp}/\${path}"
  if ! git -C "\${tmp}" check-ignore -q -- "\${path}"; then
    printf 'FAIL: expected ignored path: %s\n' "\${path}" >&2
    git -C "\${tmp}" check-ignore -v -- "\${path}" || true
    exit 1
  fi
done

allowed=(
  ".env.example" "nested/.env.example"
  "README.md" "nested/notes.txt"
)
for path in "\${allowed[@]}"; do
  mkdir -p "\${tmp}/$(dirname "\${path}")"
  : > "\${tmp}/\${path}"
  if git -C "\${tmp}" check-ignore -q -- "\${path}"; then
    printf 'FAIL: expected trackable path: %s\n' "\${path}" >&2
    git -C "\${tmp}" check-ignore -v -- "\${path}" || true
    exit 1
  fi
done

printf 'PASS: %d ignored-path probes and %d trackable-path probes\n' "\${#ignored[@]}" "\${#allowed[@]}"
