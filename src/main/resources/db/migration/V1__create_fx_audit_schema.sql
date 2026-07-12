CREATE TABLE market_rates (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    source_currency VARCHAR(3) NOT NULL,
    target_currency VARCHAR(3) NOT NULL,
    rate NUMERIC(38, 18) NOT NULL,
    effective_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT ck_market_rates_distinct_currencies CHECK (source_currency <> target_currency),
    CONSTRAINT ck_market_rates_source_currency CHECK (source_currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_market_rates_target_currency CHECK (target_currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_market_rates_positive_rate CHECK (rate > 0),
    CONSTRAINT uq_market_rates_pair_effective UNIQUE (source_currency, target_currency, effective_at)
);

CREATE INDEX idx_market_rates_pair_effective_desc
    ON market_rates (source_currency, target_currency, effective_at DESC);

CREATE TABLE audit_results (
    transaction_id VARCHAR(100) PRIMARY KEY,
    payload_fingerprint CHAR(64) NOT NULL UNIQUE,
    psp VARCHAR(100) NOT NULL,
    source_currency VARCHAR(3) NOT NULL,
    target_currency VARCHAR(3) NOT NULL,
    source_amount NUMERIC(38, 18) NOT NULL,
    target_amount NUMERIC(38, 18) NOT NULL,
    transaction_timestamp TIMESTAMPTZ NOT NULL,
    market_rate NUMERIC(38, 18) NOT NULL,
    applied_rate NUMERIC(38, 18) NOT NULL,
    spread_percent NUMERIC(38, 18) NOT NULL,
    flagged BOOLEAN NOT NULL,
    severity VARCHAR(6) NOT NULL,
    estimated_loss NUMERIC(38, 18) NOT NULL,
    audited_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_audit_results_distinct_currencies CHECK (source_currency <> target_currency),
    CONSTRAINT ck_audit_results_source_currency CHECK (source_currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_audit_results_target_currency CHECK (target_currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_audit_results_positive_source_amount CHECK (source_amount > 0),
    CONSTRAINT ck_audit_results_positive_target_amount CHECK (target_amount > 0),
    CONSTRAINT ck_audit_results_positive_market_rate CHECK (market_rate > 0),
    CONSTRAINT ck_audit_results_positive_applied_rate CHECK (applied_rate > 0),
    CONSTRAINT ck_audit_results_nonnegative_loss CHECK (estimated_loss >= 0),
    CONSTRAINT ck_audit_results_severity CHECK (severity IN ('GREEN', 'YELLOW', 'RED')),
    CONSTRAINT ck_audit_results_flag_severity CHECK (flagged = (severity = 'RED')),
    CONSTRAINT ck_audit_results_fingerprint CHECK (payload_fingerprint ~ '^[0-9a-f]{64}$')
);

CREATE INDEX idx_audit_results_flagged_timestamp
    ON audit_results (flagged, transaction_timestamp DESC, transaction_id);

CREATE INDEX idx_audit_results_pair
    ON audit_results (source_currency, target_currency);

CREATE INDEX idx_audit_results_target_currency
    ON audit_results (target_currency);
