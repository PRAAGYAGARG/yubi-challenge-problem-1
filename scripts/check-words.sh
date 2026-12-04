#!/usr/bin/env bash
set -euo pipefail

if [ ! -f "SUBMISSION.md" ]; then
  echo "ERROR: SUBMISSION.md not found" >&2
  exit 1
fi

words=$(wc -w < SUBMISSION.md | tr -d '[:space:]')
echo "SUBMISSION.md word count: $words"
if [ "$words" -gt 800 ]; then
  echo "ERROR: SUBMISSION.md exceeds 800 words ($words > 800)" >&2
  exit 1
fi
echo "Word limit check passed."
