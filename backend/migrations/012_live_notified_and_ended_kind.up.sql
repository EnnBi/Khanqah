-- Remember whether listeners were alerted when a broadcast started, so that ending it alerts
-- them only if the start did (a broadcast begun quietly should end quietly), and allow the
-- feed to hold the "broadcast ended" alert.
ALTER TABLE live_sessions ADD COLUMN notified BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE notifications DROP CONSTRAINT notifications_kind_check;
ALTER TABLE notifications ADD CONSTRAINT notifications_kind_check
  CHECK (kind IN ('live', 'live_ended', 'content', 'announcement'));
