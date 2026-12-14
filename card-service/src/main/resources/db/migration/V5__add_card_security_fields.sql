ALTER TABLE cards

ADD COLUMN failed_otp_attempts INT NOT NULL DEFAULT 0,

ADD COLUMN blocked_at DATETIME(6) NULL,

ADD COLUMN otp_locked_until DATETIME(6) NULL,

ADD COLUMN activated_at DATETIME(6) NULL,

ADD COLUMN deactivated_at DATETIME(6) NULL,

ADD CONSTRAINT chk_cards_failed_otp_attempts
CHECK (failed_otp_attempts BETWEEN 0 AND 3);