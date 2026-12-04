# Yubi Engineering Campus Challenge — Problem 1: High-Precision Bond Pricing Engine

Deterministic, high-throughput bond pricing engine in Java 21 and Spring Boot 3.5 with replayable SHA-256 pricing traces and a self-verifying dual-solver oracle.

## Quick Start

```bash
make run
```

Without `make` (Windows / PowerShell):

```powershell
docker build -t yubi-bond-engine:1.0.0 .
docker run --rm -v "${PWD}/out:/app/out" yubi-bond-engine:1.0.0
```

*(Full README sections, measured benchmarks, and architecture diagrams are populated as build phases complete in P9.)*
