-- An address is proved either to finish a registration or to replace the one an account has.
ALTER TABLE email_verification_tokens
    ADD COLUMN purpose varchar(16) NOT NULL DEFAULT 'REGISTRATION',
    ADD CONSTRAINT email_verification_tokens_purpose_check CHECK (purpose IN ('REGISTRATION', 'CHANGE'));
