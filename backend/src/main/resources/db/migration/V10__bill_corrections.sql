-- A recalculated bill is a new version that points at the one it replaces, with the reason.
ALTER TABLE bill ADD COLUMN corrects_version INT;
ALTER TABLE bill ADD COLUMN correction_reason TEXT;
