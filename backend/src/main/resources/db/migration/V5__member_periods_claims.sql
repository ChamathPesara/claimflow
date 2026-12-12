ALTER TABLE member ADD COLUMN emp_no_raw TEXT;
-- A member who left and rejoined has one row per period of cover.
ALTER TABLE member DROP CONSTRAINT member_company_id_policy_id_member_id_key;
ALTER TABLE member ADD CONSTRAINT member_period_uk UNIQUE (company_id, policy_id, member_id, start_dt);
-- Used amount arrives later in a second file; until then the balance carries a warning.
ALTER TABLE member_family ADD COLUMN used_amount_supplied BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE claim ADD COLUMN member_pk BIGINT;
ALTER TABLE claim ADD FOREIGN KEY (company_id, member_pk) REFERENCES member (company_id, id);
