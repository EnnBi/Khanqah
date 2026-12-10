package handler

import (
	"context"
	"errors"
	"log"
	"net/http"
	"os"
	"strings"
	"time"

	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgtype"
	"github.com/jackc/pgx/v5/pgxpool"

	dbgen "khanqah/api/internal/db/generated"
	"khanqah/api/internal/msg91"
)

// Login by phone OTP through MSG91. MSG91 makes up, texts and checks the code, so nothing
// secret is kept here: the otps row only remembers which MSG91 request belongs to which phone
// (in otp_hash, which for these rows holds MSG91's request id), plus the usual send and
// attempt limits. The older /auth/otp/* endpoints (AWS SNS) stay for the Shaykh app.

// otpProvider is the part of *msg91.Client the handlers use.
type otpProvider interface {
	Send(ctx context.Context, identifier string) (string, error)
	Verify(ctx context.Context, reqID, code string) error
}

type otpStore interface {
	loginStore
	CountRecentOTPsByPhone(ctx context.Context, phone string) (int64, error)
	CreateOTP(ctx context.Context, arg dbgen.CreateOTPParams) (dbgen.Otp, error)
	GetLatestOTPByPhone(ctx context.Context, phone string) (dbgen.Otp, error)
	IncrementOTPAttempts(ctx context.Context, id pgtype.UUID) (dbgen.Otp, error)
	MarkOTPUsed(ctx context.Context, id pgtype.UUID) error
}

const (
	otpValidFor      = 15 * time.Minute // MSG91's own expiry; the widget minimum
	otpSendsPer10m   = 3
	otpMaxBadGuesses = 3
)

// canonicalPhone turns whatever the app sent into "+<country code><number>", the form the
// user app already sends. Spelling variants of one number must not get separate send limits
// or separate accounts. A bare 10-digit number is taken to be Indian.
func canonicalPhone(raw string) (string, bool) {
	digits := strings.Map(func(r rune) rune {
		if r >= '0' && r <= '9' {
			return r
		}
		return -1
	}, raw)
	if len(digits) == 10 {
		digits = "91" + digits
	}
	if len(digits) < 11 || len(digits) > 15 {
		return "", false
	}
	return "+" + digits, true
}

func validOTPCode(code string) bool {
	if len(code) < 4 || len(code) > 8 {
		return false
	}
	for _, r := range code {
		if r < '0' || r > '9' {
			return false
		}
	}
	return true
}

// SendOTPMSG91 godoc
//
//	@Summary		Send OTP (MSG91)
//	@Description	Text a one-time code to a phone number. Rate-limited to 3 requests per 10 minutes per phone number.
//	@Tags			auth
//	@Accept			json
//	@Produce		json
//	@Param			body	body		sendOTPRequest	true	"Phone number"
//	@Success		200		{object}	otpSentResponse
//	@Failure		400		{object}	errorResponse
//	@Failure		429		{object}	errorResponse
//	@Failure		502		{object}	errorResponse
//	@Router			/auth/msg91/send [post]
func SendOTPMSG91(pool *pgxpool.Pool, client *msg91.Client) http.HandlerFunc {
	return sendOTPMSG91(dbgen.New(pool), client, client.Configured())
}

func sendOTPMSG91(q otpStore, provider otpProvider, configured bool) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		if !configured {
			writeError(w, http.StatusServiceUnavailable, "phone login is not available right now")
			return
		}
		var req struct {
			Phone string `json:"phone"`
		}
		if err := decodeJSON(r, &req); err != nil {
			writeError(w, http.StatusBadRequest, "phone is required")
			return
		}
		phone, ok := canonicalPhone(req.Phone)
		if !ok {
			writeError(w, http.StatusBadRequest, "invalid phone number")
			return
		}

		count, err := q.CountRecentOTPsByPhone(r.Context(), phone)
		if err != nil {
			writeError(w, http.StatusInternalServerError, "internal error")
			return
		}
		if count >= otpSendsPer10m {
			writeError(w, http.StatusTooManyRequests, "too many OTP requests, try again in 10 minutes")
			return
		}

		reqID, err := provider.Send(r.Context(), strings.TrimPrefix(phone, "+"))
		if err != nil {
			log.Printf("msg91 send: %v", err)
			writeError(w, http.StatusBadGateway, "failed to send SMS")
			return
		}
		if _, err := q.CreateOTP(r.Context(), dbgen.CreateOTPParams{
			Phone:     phone,
			OtpHash:   reqID,
			ExpiresAt: pgtype.Timestamptz{Time: time.Now().Add(otpValidFor), Valid: true},
		}); err != nil {
			writeError(w, http.StatusInternalServerError, "internal error")
			return
		}

		writeJSON(w, http.StatusOK, map[string]string{"message": "OTP sent"})
	}
}

// VerifyOTPMSG91 godoc
//
//	@Summary		Verify OTP (MSG91)
//	@Description	Check the code and receive JWT access + refresh tokens. Creates the user on first login.
//	@Tags			auth
//	@Accept			json
//	@Produce		json
//	@Param			body	body		verifyOTPRequest	true	"Phone and OTP"
//	@Success		200		{object}	verifyOTPResponse
//	@Failure		400		{object}	errorResponse
//	@Failure		401		{object}	errorResponse
//	@Failure		502		{object}	errorResponse
//	@Router			/auth/msg91/verify [post]
func VerifyOTPMSG91(pool *pgxpool.Pool, client *msg91.Client) http.HandlerFunc {
	secret := os.Getenv("JWT_SECRET")
	if secret == "" {
		panic("JWT_SECRET must be set")
	}
	shaykhPhone := os.Getenv("SHAYKH_PHONE")
	if canonical, ok := canonicalPhone(shaykhPhone); ok {
		shaykhPhone = canonical // compared against canonical numbers
	}
	return verifyOTPMSG91(dbgen.New(pool), client, client.Configured(), secret, shaykhPhone)
}

func verifyOTPMSG91(q otpStore, provider otpProvider, configured bool, secret, shaykhPhone string) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		if !configured {
			writeError(w, http.StatusServiceUnavailable, "phone login is not available right now")
			return
		}
		var req struct {
			Phone string `json:"phone"`
			OTP   string `json:"otp"`
			Name  string `json:"name"`
		}
		if err := decodeJSON(r, &req); err != nil || req.Phone == "" || req.OTP == "" {
			writeError(w, http.StatusBadRequest, "phone and otp are required")
			return
		}
		phone, ok := canonicalPhone(req.Phone)
		if !ok || !validOTPCode(req.OTP) {
			writeError(w, http.StatusBadRequest, "invalid phone number or code")
			return
		}

		row, err := q.GetLatestOTPByPhone(r.Context(), phone)
		if err != nil {
			if errors.Is(err, pgx.ErrNoRows) {
				writeError(w, http.StatusUnauthorized, "invalid or expired OTP")
			} else {
				writeError(w, http.StatusInternalServerError, "internal error")
			}
			return
		}
		if row.Attempts >= otpMaxBadGuesses {
			writeError(w, http.StatusUnauthorized, "OTP invalidated due to too many attempts")
			return
		}

		switch err := provider.Verify(r.Context(), row.OtpHash, req.OTP); {
		case errors.Is(err, msg91.ErrInvalidOTP):
			_, _ = q.IncrementOTPAttempts(r.Context(), row.ID)
			writeError(w, http.StatusUnauthorized, "invalid OTP")
			return
		case err != nil:
			// MSG91 was unreachable or refused us: not the user's mistake, so no attempt is spent.
			log.Printf("msg91 verify: %v", err)
			writeError(w, http.StatusBadGateway, "could not check the code, try again")
			return
		}
		if err := q.MarkOTPUsed(r.Context(), row.ID); err != nil {
			writeError(w, http.StatusInternalServerError, "internal error")
			return
		}

		completeLogin(w, r, q, secret, shaykhPhone, phone, req.Name)
	}
}
