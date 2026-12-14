ALTER TABLE claim ADD COLUMN claim_type TEXT NOT NULL DEFAULT 'CASHLESS';
-- With no rows for a company, the built-in list is used (discharge summary, final bill with break-up).
CREATE TABLE required_document (
  id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  company_id BIGINT NOT NULL REFERENCES organisation,
  claim_type TEXT NOT NULL,
  name TEXT NOT NULL,
  UNIQUE (company_id, claim_type, name)
);
-- Files are kept in the database for now (15 MB each). Nothing is deleted; a new upload is a new row.
CREATE TABLE claim_document (
  id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  company_id BIGINT NOT NULL,
  claim_id BIGINT NOT NULL,
  doc_type TEXT NOT NULL,
  file_name TEXT NOT NULL,
  content_type TEXT NOT NULL,
  size_bytes BIGINT NOT NULL,
  content BYTEA NOT NULL,
  uploaded_by BIGINT NOT NULL,
  uploaded_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  FOREIGN KEY (company_id, claim_id) REFERENCES claim (company_id, id),
  FOREIGN KEY (company_id, uploaded_by) REFERENCES app_user (company_id, id)
);
CREATE INDEX claim_document_claim_idx ON claim_document (company_id, claim_id);
