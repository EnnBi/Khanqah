-- The day a recording was made (the session/event date), kept apart from titles and from
-- created_at, which is only when it was uploaded. Existing rows take their upload day, the
-- best guess available; admins can correct them. New rows default to today in India, so the
-- previous release (which does not send the column) keeps inserting fine.
ALTER TABLE content
  ADD COLUMN recorded_on DATE NOT NULL DEFAULT ((NOW() AT TIME ZONE 'Asia/Kolkata')::date);

UPDATE content SET recorded_on = (created_at AT TIME ZONE 'Asia/Kolkata')::date;

CREATE INDEX content_recorded_on_idx ON content (recorded_on DESC, created_at DESC);
