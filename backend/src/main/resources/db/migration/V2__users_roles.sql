CREATE TABLE role (
  id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  company_id BIGINT NOT NULL REFERENCES organisation,
  code TEXT NOT NULL CHECK (code IN ('ADMIN','DESK_EXECUTIVE','MEDICAL_OFFICER',
    'SENIOR_MEDICAL_OFFICER','INSURER_VIEWER','ACCOUNTS')),
  UNIQUE (company_id, code),
  UNIQUE (company_id, id)
);
CREATE TABLE app_user (
  id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  company_id BIGINT NOT NULL REFERENCES organisation,
  username TEXT NOT NULL UNIQUE,
  password_hash TEXT NOT NULL,
  role_id BIGINT NOT NULL,
  insurer_id BIGINT,  -- set only for insurer viewers
  active BOOLEAN NOT NULL DEFAULT TRUE,
  UNIQUE (company_id, id),
  FOREIGN KEY (company_id, role_id) REFERENCES role (company_id, id),
  FOREIGN KEY (company_id, insurer_id) REFERENCES insurer (company_id, id)
);
CREATE TABLE user_branch (
  company_id BIGINT NOT NULL,
  user_id BIGINT NOT NULL,
  branch_id BIGINT NOT NULL,
  PRIMARY KEY (user_id, branch_id),
  FOREIGN KEY (company_id, user_id) REFERENCES app_user (company_id, id),
  FOREIGN KEY (company_id, branch_id) REFERENCES branch (company_id, id)
);
