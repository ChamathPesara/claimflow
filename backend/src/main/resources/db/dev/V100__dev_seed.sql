CREATE EXTENSION IF NOT EXISTS pgcrypto;
INSERT INTO organisation(name) VALUES ('Arogya Mitra (dev)'),('Other Company (dev)');
INSERT INTO branch(company_id,code,name) SELECT company_id,'HYD1','Begumpet' FROM organisation WHERE name LIKE 'Arogya%';
INSERT INTO branch(company_id,code,name) SELECT company_id,'OTH1','Other branch' FROM organisation WHERE name LIKE 'Other%';
INSERT INTO insurer(company_id,name) SELECT company_id,'Insurer A (dev)' FROM organisation WHERE name LIKE 'Arogya%';
INSERT INTO insurer(company_id,name) SELECT company_id,'Insurer B (dev)' FROM organisation WHERE name LIKE 'Arogya%';
INSERT INTO insurer(company_id,name) SELECT company_id,'Other Insurer (dev)' FROM organisation WHERE name LIKE 'Other%';
INSERT INTO role(company_id,code) SELECT o.company_id,c FROM organisation o,
  unnest(ARRAY['ADMIN','DESK_EXECUTIVE','MEDICAL_OFFICER','SENIOR_MEDICAL_OFFICER','INSURER_VIEWER','ACCOUNTS']) c;
INSERT INTO app_user(company_id,username,password_hash,role_id,insurer_id)
SELECT o.company_id,v.u,crypt('Dev#12345',gen_salt('bf')),r.id,
  (SELECT i.id FROM insurer i WHERE i.company_id=o.company_id AND i.name=v.ins)
FROM (VALUES ('desk1','DESK_EXECUTIVE',NULL,'Arogya'),('mo1','MEDICAL_OFFICER',NULL,'Arogya'),
  ('viewerA','INSURER_VIEWER','Insurer A (dev)','Arogya'),('otherdesk','DESK_EXECUTIVE',NULL,'Other')) v(u,rc,ins,co)
JOIN organisation o ON o.name LIKE v.co||'%'
JOIN role r ON r.company_id=o.company_id AND r.code=v.rc;
INSERT INTO user_branch(company_id,user_id,branch_id)
SELECT u.company_id,u.id,b.id FROM app_user u JOIN branch b ON b.company_id=u.company_id
WHERE u.username IN ('desk1','otherdesk');
