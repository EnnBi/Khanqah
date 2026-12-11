-- name: CreateNotification :one
INSERT INTO notifications (kind, title_en, body_en, title_ur, body_ur, ref_id, sent_by)
VALUES ($1, $2, $3, $4, $5, $6, $7)
RETURNING *;

-- name: ListNotifications :many
SELECT * FROM notifications ORDER BY created_at DESC, id LIMIT $1 OFFSET $2;

-- name: DeleteNotification :execrows
DELETE FROM notifications WHERE id = $1;
