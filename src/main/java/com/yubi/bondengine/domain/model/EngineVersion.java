package com.yubi.bondengine.domain.model;

/**
 * Semantic numeric version for deterministic trace and replay verification (ADR-12).
 * Bump manually whenever numeric behaviour changes.
 */
public final class EngineVersion {

    public static final String ENGINE_NUMERIC_VERSION = "1.0.0";

    private EngineVersion() {
    }
}
