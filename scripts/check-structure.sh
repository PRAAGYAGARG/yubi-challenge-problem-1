#!/usr/bin/env bash
set -euo pipefail

required_files=("README.md" "SUBMISSION.md" "Dockerfile")
required_dirs=("src" "tests")

for f in "${required_files[@]}"; do
  if [ ! -f "$f" ]; then
    echo "ERROR: Missing required root file: $f" >&2
    exit 1
  fi
done

for d in "${required_dirs[@]}"; do
  if [ ! -d "$d" ]; then
    echo "ERROR: Missing required root directory: $d" >&2
    exit 1
  fi
done

allowed="README.md SUBMISSION.md Dockerfile src tests pom.xml Makefile docker-compose.yml .dockerignore .gitignore .github docs scripts LICENSE .git target out"

for entry in .* *; do
  [ "$entry" = "." ] && continue
  [ "$entry" = ".." ] && continue
  [ ! -e "$entry" ] && continue
  if [ "$entry" = ".vscode" ] && command -v git >/dev/null 2>&1 && [ -d .git ] && git check-ignore -q .vscode; then
    continue
  fi
  matched=0
  for a in $allowed; do
    if [ "$entry" = "$a" ]; then
      matched=1
      break
    fi
  done
  if [ "$matched" -eq 0 ]; then
    echo "ERROR: Disallowed root entry: $entry" >&2
    exit 1
  fi
done

echo "Structure check passed."
