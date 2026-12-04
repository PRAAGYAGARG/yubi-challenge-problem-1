package com.yubi.bondengine.application.port.out;

/**
 * Outbound port for reading per-feed sequence cursors (Section 10.1, 10.5).
 */
public interface FeedCursorRepository {

    long getLastSeq(String feedId);
}
