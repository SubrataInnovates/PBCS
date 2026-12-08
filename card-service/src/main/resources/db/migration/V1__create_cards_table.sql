
CREATE TABLE cards (

    id BIGINT NOT NULL AUTO_INCREMENT,

    card_reference CHAR(36)
        CHARACTER SET ascii COLLATE ascii_bin NOT NULL,

    owner_user_id VARCHAR(128)
        COLLATE utf8mb4_0900_bin NOT NULL,

    card_holder_name VARCHAR(100) NOT NULL,

    last_four_digits CHAR(4) NOT NULL,

    balance DECIMAL(19, 2) NOT NULL DEFAULT 0.00,

    currency CHAR(3) NOT NULL DEFAULT 'INR',

    status VARCHAR(25) NOT NULL DEFAULT 'PENDING_ACTIVATION',

    expiry_date DATE NOT NULL,

    version BIGINT NOT NULL DEFAULT 0,

    created_at DATETIME(6) NOT NULL,

    updated_at DATETIME(6) NOT NULL,

    CONSTRAINT pk_cards
        PRIMARY KEY (id),

    CONSTRAINT uk_cards_reference
        UNIQUE (card_reference),

    CONSTRAINT chk_cards_balance
        CHECK (balance >= 0),

    CONSTRAINT chk_cards_currency
        CHECK (currency = 'INR'),

    CONSTRAINT chk_cards_status
        CHECK (status IN (
            'PENDING_ACTIVATION',
            'ACTIVE',
            'INACTIVE',
            'BLOCKED'
        )),

    INDEX idx_cards_owner_status (owner_user_id, status)

) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci;
