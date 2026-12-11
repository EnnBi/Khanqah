DELETE FROM notifications WHERE kind = 'live_ended';
ALTER TABLE notifications DROP CONSTRAINT notifications_kind_check;
ALTER TABLE notifications ADD CONSTRAINT notifications_kind_check
  CHECK (kind IN ('live', 'content', 'announcement'));
ALTER TABLE live_sessions DROP COLUMN IF EXISTS notified;
