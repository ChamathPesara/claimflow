-- Approved amounts are held against the family at once (R19). The checks stop an overrun even if code is wrong.
ALTER TABLE member_family ADD COLUMN held_paise BIGINT NOT NULL DEFAULT 0 CHECK (held_paise >= 0);
ALTER TABLE member_family ADD CONSTRAINT held_within_balance CHECK (held_paise <= balance_paise);
ALTER TABLE claim ADD COLUMN held_paise BIGINT NOT NULL DEFAULT 0 CHECK (held_paise >= 0);
ALTER TABLE claim ADD COLUMN first_response_at TIMESTAMPTZ;
ALTER TABLE claim ADD COLUMN query_started_at TIMESTAMPTZ;
ALTER TABLE claim ADD COLUMN query_seconds NUMERIC NOT NULL DEFAULT 0;
CREATE TABLE claim_approval (
  id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  company_id BIGINT NOT NULL,
  claim_id BIGINT NOT NULL,
  kind TEXT NOT NULL CHECK (kind IN ('INITIAL','ENHANCEMENT')),
  amount_paise BIGINT NOT NULL CHECK (amount_paise > 0),
  approved_by BIGINT NOT NULL,
  approved_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  FOREIGN KEY (company_id, claim_id) REFERENCES claim (company_id, id),
  FOREIGN KEY (company_id, approved_by) REFERENCES app_user (company_id, id)
);
