
CREATE TABLE card_transactions (

    id BIGINT NOT NULL AUTO_INCREMENT,

    transaction_reference CHAR(36)
        CHARACTER SET ascii COLLATE ascii_bin NOT NULL,

    card_id BIGINT NOT NULL,

    transaction_type VARCHAR(20) NOT NULL,

    amount DECIMAL(19, 2) NOT NULL,

    balance_before DECIMAL(19, 2) NOT NULL,

    balance_after DECIMAL(19, 2) NOT NULL,

    description VARCHAR(255),

    created_at DATETIME(6) NOT NULL,

    CONSTRAINT pk_card_transactions
        PRIMARY KEY (id),

    CONSTRAINT uk_transaction_reference
        UNIQUE (transaction_reference),

    CONSTRAINT fk_transactions_card
        FOREIGN KEY (card_id)
        REFERENCES cards(id)
        ON DELETE RESTRICT,

    CONSTRAINT chk_transaction_amount
        CHECK (amount > 0),

    CONSTRAINT chk_transaction_type
        CHECK (transaction_type IN ('RELOAD', 'DEBIT')),

    CONSTRAINT chk_transaction_balances
        CHECK (
            balance_before >= 0
            AND balance_after >= 0
        ),

    CONSTRAINT chk_transaction_calculation
        CHECK (
            (transaction_type = 'RELOAD'
                AND balance_after = balance_before + amount)
            OR
            (transaction_type = 'DEBIT'
                AND balance_after = balance_before - amount)
        ),

    INDEX idx_transactions_card_created
        (card_id, created_at DESC, id DESC)

) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci;
