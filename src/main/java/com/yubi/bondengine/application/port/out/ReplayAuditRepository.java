package com.yubi.bondengine.application.port.out;

import com.yubi.bondengine.domain.trace.ReplayVerifier;

/**
 * Outbound port for recording replay verification audits (Section 7.6, 10.1).
 */
public interface ReplayAuditRepository {

    void save(String inputHash, ReplayVerifier.ReplayResult result);
}
