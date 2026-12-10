-- Lock and increment this row in the same transaction as the claim insert (no gaps).
CREATE TABLE claim_number_counter (
  company_id BIGINT NOT NULL,
  branch_id BIGINT NOT NULL,
  financial_year INT NOT NULL,
  last_number INT NOT NULL,
  PRIMARY KEY (company_id, branch_id, financial_year),
  FOREIGN KEY (company_id, branch_id) REFERENCES branch (company_id, id)
);
-- Member and hospital links come in a later migration. CANCELLED rules are still open.
CREATE TABLE claim (
  id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  company_id BIGINT NOT NULL,
  branch_id BIGINT NOT NULL,
  insurer_id BIGINT NOT NULL,
  claim_number TEXT NOT NULL,
  stage TEXT NOT NULL CHECK (stage IN ('REGISTERED','UNDER_REVIEW','QUERY_RAISED',
    'INITIALLY_APPROVED','ENHANCEMENT_REQUESTED','FINAL_BILL_RECEIVED',
    'FINALLY_APPROVED','DENIED','CLOSED','CANCELLED')),
  admission_date DATE NOT NULL,
  version BIGINT NOT NULL DEFAULT 0,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (company_id, claim_number),
  UNIQUE (company_id, id),
  FOREIGN KEY (company_id, branch_id) REFERENCES branch (company_id, id),
  FOREIGN KEY (company_id, insurer_id) REFERENCES insurer (company_id, id)
);
CREATE TABLE claim_stage_history (
  id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  company_id BIGINT NOT NULL,
  claim_id BIGINT NOT NULL,
  from_stage TEXT,
  to_stage TEXT NOT NULL,
  changed_by BIGINT NOT NULL,
  branch_id BIGINT NOT NULL,
  reason TEXT,
  changed_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  FOREIGN KEY (company_id, claim_id) REFERENCES claim (company_id, id),
  FOREIGN KEY (company_id, changed_by) REFERENCES app_user (company_id, id),
  FOREIGN KEY (company_id, branch_id) REFERENCES branch (company_id, id)
);
CREATE FUNCTION forbid_change() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN RAISE EXCEPTION 'history is append-only'; END $$;
CREATE TRIGGER history_append_only BEFORE UPDATE OR DELETE ON claim_stage_history
  FOR EACH ROW EXECUTE FUNCTION forbid_change();
