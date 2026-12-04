# Pinned Dependencies and Container Digests

All versions satisfy the pinned supply-chain stability rule: highest stable release at least 14 days old as of `2026-12-04` (released on or before `2026-11-20`), verified against Maven Central and Docker Hub.

## Maven Artifacts

| Artifact | Pinned Version | Release Date (UTC) | Purpose |
| --- | --- | --- | --- |
| `org.springframework.boot:spring-boot-starter-parent` | `3.5.16` | 2026-06-25 | Spring Boot 3.5.x BOM and build parent |
| `org.springdoc:springdoc-openapi-starter-webmvc-ui` | `2.8.17` | 2026-04-11 | OpenAPI 3 + Swagger UI (highest 2.8.x for Boot 3.5) |
| `ch.obermuhlner:big-math` | `2.3.2` | 2022-11-13 | Arbitrary-precision `BigDecimalMath.pow`/`exp` |
| `net.jqwik:jqwik` | `1.9.3` | 2025-06-07 | Property-based invariant testing |
| `com.tngtech.archunit:archunit-junit5` | `1.4.2` | 2026-04-18 | Hexagonal layering and determinism rules |
| `org.jacoco:jacoco-maven-plugin` | `0.8.16` | 2026-10-26 | Code coverage reporting and gate checks |
| `org.pitest:pitest-maven` | `1.30.2` | 2026-11-05 | Mutation testing |
| `org.pitest:pitest-junit5-plugin` | `1.2.3` | 2025-05-20 | JUnit 5 plugin for PIT |
| `org.apache.maven.plugins:maven-enforcer-plugin` | `3.7.0` | 2026-10-26 | Build hygiene enforcement |
| `org.codehaus.mojo:extra-enforcer-rules` | `1.12.1` | 2026-09-11 | `banDynamicVersions` rule (`1.13.0` excluded: < 14 days old) |

## Docker Images (Tag + SHA-256 Digest)

| Image | Pinned Reference |
| --- | --- |
| `maven:3.9.9-eclipse-temurin-21` | `maven:3.9.9-eclipse-temurin-21@sha256:3a4ab3276a087bf276f79cae96b1af04f53731bec53fb2e651aca79e4b10211e` |
| `eclipse-temurin:21-jre` | `eclipse-temurin:21-jre@sha256:6685f53f44eb3e4878625c6995e05384066e9d400df2eb18fcc7888740492ec7` |
| `postgres:16-alpine` | `postgres:16-alpine@sha256:f2f98726820d0342055351c6e9d36e705f5bfffb3dd53ff556325114b08afb6d` |
| `apache/kafka:3.9.1` | `apache/kafka:3.9.1@sha256:4ceccc577f03f51f6af8dbfda55194d0d892f4fa7913ffbded567ce3895622ed` |

## GitHub Actions (Pinned Commit SHAs)

| Action | Tag | Pinned Commit SHA |
| --- | --- | --- |
| `actions/checkout` | `v7.0.1` | `3d3c42e5aac5ba805825da76410c181273ba90b1` |
| `actions/setup-java` | `v6.3.0` | `d1374f8ac74474200d16ef8ecee22c7ae7a51880` |
| `actions/upload-artifact` | `v7.0.2` | `cf430e030ddbb5b0abf93d22962f4752f3646cd9` |
