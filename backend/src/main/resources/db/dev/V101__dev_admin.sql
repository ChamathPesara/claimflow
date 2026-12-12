INSERT INTO app_user(company_id,username,password_hash,role_id)
SELECT o.company_id,'admin1',crypt('Dev#12345',gen_salt('bf')),r.id
FROM organisation o JOIN role r ON r.company_id=o.company_id AND r.code='ADMIN'
WHERE o.name LIKE 'Arogya%';
