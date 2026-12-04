#!/usr/bin/env bash
set -euo pipefail

images=(
  "maven:3.9.9-eclipse-temurin-21"
  "eclipse-temurin:21-jre"
  "postgres:16-alpine"
  "apache/kafka:3.9.1"
)

for img in "${images[@]}"; do
  digest=$(docker buildx imagetools inspect "$img" --format "{{.Manifest.Digest}}")
  if [ -z "$digest" ]; then
    echo "ERROR: Failed to resolve digest for $img" >&2
    exit 1
  fi
  echo "${img}@${digest}"
done
