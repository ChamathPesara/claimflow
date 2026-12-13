CREATE TABLE non_payable_item (
  id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  company_id BIGINT NOT NULL REFERENCES organisation,
  name_key TEXT NOT NULL,
  name TEXT NOT NULL,
  UNIQUE (company_id, name_key)
);
-- Room-rent rule by insurer and admission date. No row means PROPORTIONATE.
CREATE TABLE room_rule (
  id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  company_id BIGINT NOT NULL,
  insurer_id BIGINT NOT NULL,
  rule TEXT NOT NULL CHECK (rule IN ('PROPORTIONATE','DIFFERENCE_ONLY')),
  effective_from DATE NOT NULL,
  effective_to DATE,
  FOREIGN KEY (company_id, insurer_id) REFERENCES insurer (company_id, id)
);
-- A corrected bill is a new version; older versions stay.
CREATE TABLE bill (
  id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  company_id BIGINT NOT NULL,
  claim_id BIGINT NOT NULL,
  version INT NOT NULL,
  room_rule TEXT NOT NULL,
  room_days INT,
  room_charged_per_day_paise BIGINT,
  room_limit_per_day_paise BIGINT,
  proportion_num BIGINT,
  proportion_den BIGINT,
  billed_paise BIGINT NOT NULL,
  deducted_paise BIGINT NOT NULL,
  admissible_paise BIGINT NOT NULL,
  copay_pct INT NOT NULL,
  copay_paise BIGINT NOT NULL,
  final_paise BIGINT NOT NULL,
  capped BOOLEAN NOT NULL,
  patient_paise BIGINT NOT NULL,
  entered_by BIGINT NOT NULL,
  entered_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (company_id, claim_id, version),
  UNIQUE (company_id, id),
  FOREIGN KEY (company_id, claim_id) REFERENCES claim (company_id, id),
  FOREIGN KEY (company_id, entered_by) REFERENCES app_user (company_id, id)
);
CREATE TABLE bill_line (
  company_id BIGINT NOT NULL,
  bill_id BIGINT NOT NULL,
  line_no INT NOT NULL,
  category TEXT NOT NULL,
  description TEXT NOT NULL,
  implant BOOLEAN NOT NULL DEFAULT FALSE,
  billed_paise BIGINT NOT NULL,
  deducted_paise BIGINT NOT NULL,
  reason TEXT NOT NULL DEFAULT '',
  admissible_paise BIGINT NOT NULL,
  PRIMARY KEY (bill_id, line_no),
  FOREIGN KEY (company_id, bill_id) REFERENCES bill (company_id, id)
);
ALTER TABLE claim ADD COLUMN final_approved_paise BIGINT;
