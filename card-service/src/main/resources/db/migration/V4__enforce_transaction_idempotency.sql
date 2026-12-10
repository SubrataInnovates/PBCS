ALTER TABLE card_transactions

DROP CHECK chk_transaction_idempotency,

MODIFY COLUMN idempotency_key VARCHAR(64)
CHARACTER SET ascii COLLATE ascii_bin NOT NULL,

MODIFY COLUMN request_hash CHAR(64)
CHARACTER SET ascii COLLATE ascii_bin NOT NULL;