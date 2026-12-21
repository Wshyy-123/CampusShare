-- Existing reservations keep their status. New classroom reservations start pending.
ALTER TABLE reservation ADD COLUMN review_reason VARCHAR(500) NULL AFTER cancel_reason;
