package com.yubi.bondengine.adapter.out.jdbc;

import com.yubi.bondengine.application.port.out.FeedCursorRepository;
import java.util.List;
import java.util.Objects;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * PostgreSQL-backed feed sequence cursor store (Section 10.2, 10.5).
 */
@Repository
@Profile({"stack", "integration"})
public class JdbcFeedCursorRepository implements FeedCursorRepository {

    private final JdbcTemplate jdbcTemplate;

    public JdbcFeedCursorRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate, "jdbcTemplate");
    }

    @Override
    public long getLastSeq(String feedId) {
        Objects.requireNonNull(feedId, "feedId");
        List<Long> rows = jdbcTemplate.query(
                "SELECT last_seq FROM feed_cursor WHERE feed_id = ?",
                (rs, rowNum) -> rs.getLong("last_seq"),
                feedId);
        return rows.isEmpty() ? 0L : rows.get(0);
    }
}
