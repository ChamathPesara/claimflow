INSERT INTO policy(company_id,insurer_id,policy_no,corporate_name,corporate_key)
SELECT company_id,id,'DEV/A/1','Dev Corp','DEV CORP' FROM insurer WHERE name='Insurer A (dev)';
INSERT INTO policy(company_id,insurer_id,policy_no,corporate_name,corporate_key)
SELECT company_id,id,'DEV/B/1','Dev Corp B','DEV CORP B' FROM insurer WHERE name='Insurer B (dev)';
INSERT INTO member_family(company_id,policy_id,family_key,sum_insured_paise,balance_paise,floater)
SELECT company_id,id,'1',30000000,30000000,true FROM policy WHERE policy_no IN ('DEV/A/1','DEV/B/1');
INSERT INTO member(company_id,family_id,policy_id,member_id,name,relation,start_dt,end_dt,copay_pct,room_limit_type,emp_no_raw)
SELECT f.company_id,f.id,f.policy_id,v.mid,'Dev Member','SELF',v.s::date,v.e::date,0,'UNSPECIFIED','1'
FROM member_family f JOIN policy p ON p.company_id=f.company_id AND p.id=f.policy_id
JOIN (VALUES ('DEV/A/1','DEV-A1','2026-04-01','2027-03-31'),('DEV/A/1','DEV-A-OLD','2026-04-01','2026-06-30'),
 ('DEV/B/1','DEV-B1','2026-04-01','2027-03-31')) v(pno,mid,s,e) ON v.pno=p.policy_no;
INSERT INTO app_user(company_id,username,password_hash,role_id)
SELECT o.company_id,'smo1',crypt('Dev#12345',gen_salt('bf')),r.id
FROM organisation o JOIN role r ON r.company_id=o.company_id AND r.code='SENIOR_MEDICAL_OFFICER' WHERE o.name LIKE 'Arogya%';
INSERT INTO user_branch(company_id,user_id,branch_id)
SELECT u.company_id,u.id,b.id FROM app_user u JOIN branch b ON b.company_id=u.company_id AND b.code='HYD1'
WHERE u.username IN ('mo1','smo1');
