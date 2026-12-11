DROP INDEX IF EXISTS content_pending_idx;
ALTER TABLE content DROP COLUMN IF EXISTS published;
