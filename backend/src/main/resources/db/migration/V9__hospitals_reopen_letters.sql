-- Network hospital list (R10). Replacing the list switches old rows off; nothing is deleted.
CREATE TABLE hospital (
  id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  company_id BIGINT NOT NULL REFERENCES organisation,
  name TEXT NOT NULL,
  name_key TEXT NOT NULL,
  active BOOLEAN NOT NULL DEFAULT TRUE,
  UNIQUE (company_id, name_key),
  UNIQUE (company_id, id)
);
ALTER TABLE claim ADD COLUMN hospital_id BIGINT;
ALTER TABLE claim ADD COLUMN diagnosis TEXT;
ALTER TABLE claim ADD COLUMN planned_treatment TEXT;
ALTER TABLE claim ADD COLUMN letter_issued_at TIMESTAMPTZ;
ALTER TABLE claim ADD COLUMN closed_at TIMESTAMPTZ;
ALTER TABLE claim ADD FOREIGN KEY (company_id, hospital_id) REFERENCES hospital (company_id, id);
