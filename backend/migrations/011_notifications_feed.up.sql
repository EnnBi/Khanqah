-- Every push that goes to all listeners (live started, new content, an announcement an admin
-- typed) is also kept here, so both apps can show a history. Per-user read state lives on the
-- device: the feed is the same for everyone.
CREATE TABLE notifications (
  id         UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
  kind       TEXT NOT NULL CHECK (kind IN ('live', 'content', 'announcement')),
  title_en   TEXT NOT NULL,
  body_en    TEXT NOT NULL,
  title_ur   TEXT NOT NULL DEFAULT '',
  body_ur    TEXT NOT NULL DEFAULT '',
  ref_id     UUID,                                       -- the live session or content it is about
  sent_by    UUID REFERENCES users(id) ON DELETE SET NULL, -- set for announcements an admin sent
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX notifications_created_idx ON notifications (created_at DESC);
