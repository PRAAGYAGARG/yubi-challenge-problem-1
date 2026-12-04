Submission Header: Problem 1 - High-Precision Bond Pricing Engine
Candidate Name: Praagya Garg
Institution & Roll Identifier: Vellore Institute of Technology, Vellore | 23BCT0016
GitHub Repository Link: https://github.com/PRAAGYAGARG/yubi-challenge-problem-1
Target Commit Hash: pending-freeze

## 1. Problem Definition
Build a deterministic, high-throughput fixed-income pricing engine supporting schedules, day-count conventions, market-data snapshots, risk metrics, and demand elasticity.

## 2. Solution Approach with usecase
Submit term sheet, settlement date, and yield/price/curve to receive cash-flow schedules, prices, risk, and replayable hashes.

## 3. User Interface Design
Auto-generated Swagger UI (`/swagger-ui.html`) and CLI evaluation report (`out/eval-report.md`).

## 4. System Architecture and Technical Approach
Hexagonal Java 21 core with pure domain logic, EXACT (`BigDecimal`) and FAST (`double`) tiers, Kafka ingestion, and PostgreSQL persistence.

## 5. Invariants, Concurrency and Edge Conditions
Verified via ArchUnit rules, jqwik properties, golden vectors, and ordered batch execution.

## 6. Empirical Benchmarks and Performance Metrics
Not measured yet (populated in Phase P9 after `BenchmarkRunner` execution).

## 7. Trade-Off Analysis and Scalability Limits
Modular monolith with pinned Spring Boot 3.5.16 and content-addressed trace deduplication.

## 8. AI Assistance Audit Log (Mandatory)
Maintained continuously in `docs/AI_AUDIT_LOG.md` during build phases P0-P9.
