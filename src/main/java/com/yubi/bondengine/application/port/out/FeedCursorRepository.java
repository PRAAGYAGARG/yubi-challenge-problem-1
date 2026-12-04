package com.yubi.bondengine.application.port.out;

/**
 * Outbound port for reading per-feed sequence cursors.
 */
public interface FeedCursorRepository {

    long getLastSeq(String feedId);
}
