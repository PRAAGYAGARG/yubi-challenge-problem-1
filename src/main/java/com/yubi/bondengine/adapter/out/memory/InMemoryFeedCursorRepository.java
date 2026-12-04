package com.yubi.bondengine.adapter.out.memory;

import com.yubi.bondengine.application.port.out.FeedCursorRepository;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory feed sequence cursor store (Section 10.5, 13.3).
 */
public class InMemoryFeedCursorRepository implements FeedCursorRepository {

    private final Map<String, Long> cursors = new ConcurrentHashMap<>();

    @Override
    public long getLastSeq(String feedId) {
        return cursors.getOrDefault(feedId, 0L);
    }

    public void setLastSeq(String feedId, long lastSeq) {
        cursors.put(feedId, lastSeq);
    }

    public void clear() {
        cursors.clear();
    }
}
