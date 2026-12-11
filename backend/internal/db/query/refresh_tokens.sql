-- name: CreateRefreshToken :one
INSERT INTO refresh_tokens (user_id, token_hash, expires_at)
VALUES ($1, $2, $3) RETURNING *;

-- name: GetRefreshToken :one
SELECT * FROM refresh_tokens
WHERE id = $1 AND expires_at > NOW();

-- name: DeleteRefreshToken :exec
DELETE FROM refresh_tokens WHERE id = $1;

-- name: RetireRefreshToken :exec
-- A refresh token is replaced every time it is used. The old one is kept for a few minutes
-- instead of deleted, so a phone whose connection dropped before it got the reply can retry.
UPDATE refresh_tokens SET expires_at = LEAST(expires_at, NOW() + INTERVAL '10 minutes') WHERE id = $1;

-- name: DeleteExpiredRefreshTokens :exec
DELETE FROM refresh_tokens WHERE expires_at < NOW();
