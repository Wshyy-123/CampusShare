-- Store the applicant-provided classroom purpose separately from the administrator review reason.
ALTER TABLE reservation ADD COLUMN application_reason VARCHAR(100) NULL AFTER review_reason;
