package com.yubi.bondengine.domain.error;

/**
 * Contractual error codes mapped to HTTP statuses (Appendix A).
 */
public enum ErrorCode {
    VALIDATION_ERROR(400, "Validation error"),
    UNSUPPORTED_COMBINATION(422, "Unsupported combination"),
    SCHEDULE_IRREGULAR(422, "Schedule is irregular"),
    AMORTIZATION_DATE_MISMATCH(422, "Amortization date mismatch"),
    SETTLEMENT_BEFORE_ISSUE(422, "Settlement before issue"),
    BOND_MATURED(422, "Bond matured"),
    PRICE_OUT_OF_RANGE(422, "Price out of range"),
    SOLVER_FAILURE(422, "Solver failure"),
    CALENDAR_NOT_FOUND(422, "Calendar not found"),
    CURVE_NOT_FOUND(422, "Curve not found"),
    SNAPSHOT_NOT_FOUND(404, "Snapshot not found"),
    TRACE_NOT_FOUND(404, "Trace not found"),
    INSUFFICIENT_DEMAND_DATA(422, "Insufficient demand data"),
    BATCH_TOO_LARGE(413, "Batch too large"),
    TOO_MANY_REQUESTS(429, "Too many requests"),
    TIMEOUT(503, "Compute timeout"),
    DEPENDENCY_UNAVAILABLE(503, "Dependency unavailable"),
    INTERNAL_ERROR(500, "Internal error");

    private final int httpStatus;
    private final String defaultTitle;

    ErrorCode(int httpStatus, String defaultTitle) {
        this.httpStatus = httpStatus;
        this.defaultTitle = defaultTitle;
    }

    public int httpStatus() {
        return httpStatus;
    }

    public String defaultTitle() {
        return defaultTitle;
    }
}
