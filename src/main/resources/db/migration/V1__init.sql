CREATE TABLE market_data_snapshot (
    snapshot_id       BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    feed_id           TEXT        NOT NULL,
    feed_seq_to       BIGINT      NOT NULL,
    as_of_date        DATE        NOT NULL,
    content_canonical TEXT        NOT NULL,
    content_hash      CHAR(64)    NOT NULL,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_snapshot_feed_seq UNIQUE (feed_id, feed_seq_to)
);
CREATE INDEX ix_snapshot_feed_latest ON market_data_snapshot (feed_id, snapshot_id DESC);

CREATE TABLE feed_cursor (
    feed_id    TEXT        PRIMARY KEY,
    last_seq   BIGINT      NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE pricing_trace (
    input_hash        CHAR(64)    PRIMARY KEY,
    engine_version    TEXT        NOT NULL,
    numeric_policy    TEXT        NOT NULL,
    request_canonical TEXT        NOT NULL,
    trace_canonical   TEXT        NOT NULL,
    output_hash       CHAR(64)    NOT NULL,
    snapshot_id       BIGINT      NULL REFERENCES market_data_snapshot(snapshot_id),
    first_seen_at     TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE replay_audit (
    id                   BIGINT      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    input_hash           CHAR(64)    NOT NULL REFERENCES pricing_trace(input_hash),
    outcome              TEXT        NOT NULL,
    expected_output_hash CHAR(64),
    actual_output_hash   CHAR(64),
    engine_version       TEXT        NOT NULL,
    replayed_at          TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX ix_replay_input ON replay_audit (input_hash);

CREATE TABLE oracle_event (
    id           BIGINT         GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    input_hash   CHAR(64)       NOT NULL REFERENCES pricing_trace(input_hash),
    verdict      TEXT           NOT NULL,
    newton_yield NUMERIC(30,16),
    brent_yield  NUMERIC(30,16),
    yield_gap    NUMERIC(30,16),
    created_at   TIMESTAMPTZ    NOT NULL DEFAULT now()
);
CREATE INDEX ix_oracle_input ON oracle_event (input_hash);
