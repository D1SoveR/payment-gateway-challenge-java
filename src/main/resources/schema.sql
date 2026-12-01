CREATE TABLE IF NOT EXISTS payments (
    payment_id      BLOB    NOT NULL PRIMARY KEY
                            CHECK (length(payment_id) = 16),
    idempotency_key TEXT    NOT NULL UNIQUE
                            CHECK (length(idempotency_key) BETWEEN 1 AND 64),
    request_hash    TEXT    NOT NULL
                            CHECK (length(request_hash) = 64),
    requested_at    TEXT    NOT NULL,
    status          TEXT    NULL
                            CHECK (status IN ('Authorized', 'Declined')),
    card_suffix     TEXT    NOT NULL
                            CHECK (length(card_suffix) = 4
                                   AND card_suffix GLOB '[0-9][0-9][0-9][0-9]'),
    expiry_month    INTEGER NOT NULL
                            CHECK (expiry_month BETWEEN 1 AND 12),
    expiry_year     INTEGER NOT NULL
                            CHECK (expiry_year BETWEEN 2026 AND 2100),
    currency        TEXT    NOT NULL
                            CHECK (length(currency) = 3),
    amount          INTEGER NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_payments_requested_at ON payments(requested_at);
