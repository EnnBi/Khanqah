package handler

import (
	"context"
	"encoding/json"
	"errors"
	"net/http"

	"github.com/go-chi/chi/v5"
	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgtype"
	"github.com/jackc/pgx/v5/pgxpool"

	dbgen "khanqah/api/internal/db/generated"
	"khanqah/api/internal/fcm"
	"khanqah/api/internal/middleware"
)

const hlsStreamURL = "https://arrashid.ennbi.com/hls/stream.m3u8"

// StartLiveSession godoc
//	@Summary		Start live session
//	@Tags			admin
//	@Accept			json
//	@Produce		json
//	@Security		BearerAuth
//	@Param			body	body		startLiveRequest	true	"Live session data"
//	@Success		201		{object}	object
//	@Failure		400		{object}	errorResponse
//	@Router			/admin/live/start [post]
func StartLiveSession(pool *pgxpool.Pool, fcmClient *fcm.Client) http.HandlerFunc {
	q := dbgen.New(pool)
	return func(w http.ResponseWriter, r *http.Request) {
		claims := middleware.ClaimsFromContext(r.Context())
		if claims == nil {
			writeError(w, http.StatusInternalServerError, "missing auth context")
			return
		}
		var startedBy pgtype.UUID
		startedBy.Scan(claims.UserID)

		var body struct {
			CategoryID string `json:"category_id"`
			TitleEn    string `json:"title_en"`
			TitleUr    string `json:"title_ur"`
			SpeakerEn  string `json:"speaker_en"`
			SpeakerUr  string `json:"speaker_ur"`
			Notify     *bool  `json:"notify"` // absent = notify, as older apps expect
		}
		if err := json.NewDecoder(r.Body).Decode(&body); err != nil || body.CategoryID == "" {
			writeError(w, http.StatusBadRequest, "category_id is required")
			return
		}

		var catID pgtype.UUID
		if err := catID.Scan(body.CategoryID); err != nil {
			writeError(w, http.StatusBadRequest, "invalid category_id")
			return
		}

		cat, err := q.GetCategory(r.Context(), catID)
		if err != nil {
			writeError(w, http.StatusBadRequest, "category not found")
			return
		}

		titleEn := body.TitleEn
		if titleEn == "" {
			titleEn = cat.NameEn
		}
		titleUr := body.TitleUr
		if titleUr == "" {
			titleUr = cat.NameUr
		}

		notifyListeners := wantsLiveNotification(body.Notify) && notificationEnabled(r.Context(), pool, "broadcast_live")

		row, err := q.CreateLiveSession(r.Context(), dbgen.CreateLiveSessionParams{
			TitleEn:   titleEn,
			TitleUr:   titleUr,
			StreamUrl: hlsStreamURL,
			StartedBy: startedBy,
			SpeakerEn: speakerOrDefault(body.SpeakerEn, defaultSpeakerEn),
			SpeakerUr: speakerOrDefault(body.SpeakerUr, defaultSpeakerUr),
			Notified:  notifyListeners,
		})
		if err != nil {
			writeError(w, http.StatusInternalServerError, "internal error")
			return
		}
		writeJSON(w, http.StatusCreated, row)

		if notifyListeners {
			announce(r.Context(), q, fcmClient, liveNotice(row))
		}
	}
}

// wantsLiveNotification is whether the admin who starts a broadcast wants listeners alerted.
// Apps that predate the choice send nothing and keep the old behaviour. The global
// broadcast_live setting still has the last word.
func wantsLiveNotification(notify *bool) bool { return notify == nil || *notify }

// EndLiveSession godoc
//	@Summary		End live session
//	@Tags			admin
//	@Produce		json
//	@Security		BearerAuth
//	@Param			id	path		string	true	"Live session UUID"
//	@Success		200	{object}	object
//	@Failure		404	{object}	errorResponse
//	@Router			/admin/live/end/{id} [post]
func EndLiveSession(pool *pgxpool.Pool, fcmClient *fcm.Client) http.HandlerFunc {
	q := dbgen.New(pool)
	alertsOn := func(ctx context.Context) bool { return notificationEnabled(ctx, pool, "broadcast_live") }
	return endLiveSession(q, fcmClient, alertsOn)
}

type liveEnder interface {
	notificationStore
	GetLiveSessionByID(ctx context.Context, id pgtype.UUID) (dbgen.LiveSession, error)
	EndLiveSession(ctx context.Context, id pgtype.UUID) (dbgen.LiveSession, error)
}

func endLiveSession(store liveEnder, sender pushSender, alertsOn func(context.Context) bool) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		var id pgtype.UUID
		if err := id.Scan(chi.URLParam(r, "id")); err != nil {
			writeError(w, http.StatusBadRequest, "invalid id")
			return
		}
		existing, err := store.GetLiveSessionByID(r.Context(), id)
		if err != nil {
			if errors.Is(err, pgx.ErrNoRows) {
				writeError(w, http.StatusNotFound, "not found")
			} else {
				writeError(w, http.StatusInternalServerError, "internal error")
			}
			return
		}
		if existing.Status == dbgen.LiveSessionStatusEnded {
			// Ending twice is fine (the admin app retries when its connection is bad) but must
			// not alert listeners twice.
			writeJSON(w, http.StatusOK, existing)
			return
		}
		row, err := store.EndLiveSession(r.Context(), id)
		if err != nil {
			if errors.Is(err, pgx.ErrNoRows) {
				writeError(w, http.StatusNotFound, "not found")
			} else {
				writeError(w, http.StatusInternalServerError, "internal error")
			}
			return
		}
		writeJSON(w, http.StatusOK, row)

		// Tell listeners it is over only if they were told it began.
		if row.Notified && alertsOn(r.Context()) {
			announce(r.Context(), store, sender, liveEndedNotice(row))
		}
	}
}
