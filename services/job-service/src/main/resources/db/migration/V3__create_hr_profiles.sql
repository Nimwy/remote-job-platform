CREATE TABLE hr_profiles (
    hr_user_id      BIGINT       PRIMARY KEY,
    company_name    VARCHAR(150) NOT NULL,
    account_status  VARCHAR(20)  NOT NULL,
    profile_version BIGINT       NOT NULL,
    synced_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ck_hr_profiles_account_status
        CHECK (account_status IN ('ACTIVE', 'BLOCKED', 'PENDING'))
);