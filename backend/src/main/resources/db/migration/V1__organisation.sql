-- For organisation, company_id is the company itself.
CREATE TABLE organisation (
  company_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  name TEXT NOT NULL UNIQUE
);
CREATE TABLE branch (
  id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  company_id BIGINT NOT NULL REFERENCES organisation,
  code TEXT NOT NULL,
  name TEXT NOT NULL,
  UNIQUE (company_id, code),
  UNIQUE (company_id, id)
);
CREATE TABLE insurer (
  id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  company_id BIGINT NOT NULL REFERENCES organisation,
  name TEXT NOT NULL,
  UNIQUE (company_id, name),
  UNIQUE (company_id, id)
);
