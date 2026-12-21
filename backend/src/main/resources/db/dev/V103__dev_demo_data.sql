-- Demo data only (dev profile). Lets the sample bill from the client's document formats be shown without manual SQL:
-- room limit Rs. 3,000 a day and 10% co-pay for DEV-A1, and one non-payable item.
UPDATE member SET room_limit_type = 'AMOUNT', room_limit_value = 3000, copay_pct = 10 WHERE member_id = 'DEV-A1';
INSERT INTO non_payable_item(company_id, name_key, name)
SELECT company_id, 'gloves, masks', 'Gloves, masks' FROM organisation WHERE name LIKE 'Arogya%'
ON CONFLICT DO NOTHING;
