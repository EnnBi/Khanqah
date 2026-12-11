-- Broadcast recordings are saved unpublished and only reach listeners once an admin approves
-- them. Every existing row, and any row inserted by the previous release (which does not send
-- the column), stays published.
ALTER TABLE content ADD COLUMN published BOOLEAN NOT NULL DEFAULT TRUE;

CREATE INDEX content_pending_idx ON content (created_at DESC) WHERE NOT published;
