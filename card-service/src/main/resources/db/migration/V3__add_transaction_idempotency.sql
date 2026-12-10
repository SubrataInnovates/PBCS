
ALTER TABLE card_transactions

ADD COLUMN idempotency_key VARCHAR(64)
    CHARACTER SET ascii
    COLLATE ascii_bin
    NULL,

ADD COLUMN request_hash CHAR(64)
    CHARACTER SET ascii
    COLLATE ascii_bin
    NULL,

ADD CONSTRAINT uk_card_idempotency
    UNIQUE (card_id, idempotency_key),

ADD CONSTRAINT chk_transaction_idempotency
    CHECK (
        (idempotency_key IS NULL AND request_hash IS NULL)
        OR
        (idempotency_key IS NOT NULL AND request_hash IS NOT NULL)
    );
