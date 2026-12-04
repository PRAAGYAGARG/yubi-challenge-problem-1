# Build Notes

Records environment and specification resolution notes during implementation (Section 1.1).

- **P0 (2026-12-04):** Resolved all Maven versions and Docker digests per Section 12 (>= 14 days old as of 2026-12-04). Notably, `org.codehaus.mojo:extra-enforcer-rules` latest `1.13.0` was published 2026-11-22 (12 days old), so `1.12.1` (published 2026-09-11) was pinned instead to comply with the 14-day supply-chain policy.
- **P0 (2026-12-04):** Repository remote set to `https://github.com/PRAAGYAGARG/yubi-challenge-problem-1.git`, optional Kubernetes manifests omitted per user instruction.
- **P8 (2026-12-04):** Replaced `dependency:resolve-plugins` in `Dockerfile` build stage with `-Dmaven.artifact.threads=16 -DincludeScope=runtime dependency:resolve` so cold `--no-cache` Docker build + full `eval` container completes within the `< 180s` gate (`169.4s` measured).
