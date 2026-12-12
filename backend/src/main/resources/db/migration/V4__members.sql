CREATE TABLE policy (
  id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  company_id BIGINT NOT NULL REFERENCES organisation,
  insurer_id BIGINT NOT NULL,
  policy_no TEXT NOT NULL,
  corporate_name TEXT NOT NULL,
  corporate_key TEXT NOT NULL,
  UNIQUE (company_id, policy_no),
  UNIQUE (company_id, id),
  FOREIGN KEY (company_id, insurer_id) REFERENCES insurer (company_id, id)
);
-- floater stays NULL until the client says how to tell (open point 1).
CREATE TABLE member_family (
  id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  company_id BIGINT NOT NULL,
  policy_id BIGINT NOT NULL,
  family_key TEXT NOT NULL,
  sum_insured_paise BIGINT NOT NULL,
  balance_paise BIGINT NOT NULL,
  floater BOOLEAN,
  UNIQUE (company_id, policy_id, family_key),
  UNIQUE (company_id, id),
  FOREIGN KEY (company_id, policy_id) REFERENCES policy (company_id, id)
);
CREATE TABLE member (
  id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  company_id BIGINT NOT NULL,
  family_id BIGINT NOT NULL,
  policy_id BIGINT NOT NULL,
  member_id TEXT NOT NULL,
  name TEXT NOT NULL,
  mobile TEXT,
  relation TEXT NOT NULL CHECK (relation IN ('SELF','SPOUSE','CHILD','FATHER','MOTHER')),
  dob DATE,
  dob_approx BOOLEAN NOT NULL DEFAULT FALSE,
  start_dt DATE NOT NULL,
  end_dt DATE NOT NULL,
  copay_pct INT NOT NULL,
  room_limit_type TEXT NOT NULL CHECK (room_limit_type IN ('AMOUNT','PERCENT','SINGLE_AC','NO_LIMIT','UNSPECIFIED')),
  room_limit_value NUMERIC(14,2),
  UNIQUE (company_id, policy_id, member_id),
  UNIQUE (company_id, id),
  FOREIGN KEY (company_id, family_id) REFERENCES member_family (company_id, id),
  FOREIGN KEY (company_id, policy_id) REFERENCES policy (company_id, id)
);
CREATE INDEX member_name_idx ON member (company_id, lower(name));
CREATE INDEX member_mobile_idx ON member (company_id, mobile);
CREATE TABLE load_run (
  id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  company_id BIGINT NOT NULL REFERENCES organisation,
  file_name TEXT,
  status TEXT NOT NULL,
  total INT, loaded INT, corrected INT, left_out INT,
  error TEXT,
  started_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  finished_at TIMESTAMPTZ,
  UNIQUE (company_id, id)
);
CREATE TABLE load_row (
  run_id BIGINT NOT NULL REFERENCES load_run,
  company_id BIGINT NOT NULL,
  row_no INT NOT NULL,
  member_id TEXT,
  status TEXT NOT NULL CHECK (status IN ('LOADED','LOADED_WITH_CORRECTION','LEFT_OUT')),
  message TEXT NOT NULL DEFAULT '',
  PRIMARY KEY (run_id, row_no)
);
