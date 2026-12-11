package handler

import (
	"encoding/json"
	"errors"
	"io"
	"net/http"
	"time"

	"github.com/go-chi/chi/v5"
	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgtype"
	"github.com/jackc/pgx/v5/pgxpool"

	dbgen "khanqah/api/internal/db/generated"
	"khanqah/api/internal/fcm"
	"khanqah/api/internal/middleware"
)

// CreateContent godoc
//	@Summary		Create content
//	@Tags			admin
//	@Accept			json
//	@Produce		json
//	@Security		BearerAuth
//	@Param			body	body		object	true	"Content data"
//	@Success		201		{object}	object
//	@Failure		400		{object}	errorResponse
//	@Router			/admin/content [post]
func CreateContent(pool *pgxpool.Pool, fcmClient *fcm.Client) http.HandlerFunc {
	q := dbgen.New(pool)
	return func(w http.ResponseWriter, r *http.Request) {
		claims := middleware.ClaimsFromContext(r.Context())
		if claims == nil {
			writeError(w, http.StatusInternalServerError, "missing auth context")
			return
		}
		var uploaderID pgtype.UUID
		uploaderID.Scan(claims.UserID)

		var req dbgen.CreateContentParams
		if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
			writeError(w, http.StatusBadRequest, "invalid body")
			return
		}
		req.UploadedBy = uploaderID
		recordedOn, err := resolveRecordedOn(req.RecordedOn, time.Now())
		if err != nil {
			writeError(w, http.StatusBadRequest, err.Error())
			return
		}
		req.RecordedOn = recordedOn
		req.CreditEn = speakerPtrOrDefault(req.CreditEn, defaultSpeakerEn)
		req.CreditUr = speakerPtrOrDefault(req.CreditUr, defaultSpeakerUr)

		row, err := q.CreateContent(r.Context(), req)
		if err != nil {
			writeError(w, http.StatusInternalServerError, "internal error")
			return
		}
		writeJSON(w, http.StatusCreated, row)

		if notificationEnabled(r.Context(), pool, "content_upload") {
			notifyTopic(r.Context(), fcmClient, "content_upload", "New Content", row.TitleEn)
		}
	}
}

// mergeContentUpdate applies a JSON body over the existing row, so clients may send
// only the fields they change (UpdateContent otherwise overwrites every column).
func mergeContentUpdate(existing dbgen.Content, body io.Reader) (dbgen.UpdateContentParams, error) {
	req := dbgen.UpdateContentParams{
		ID:            existing.ID,
		TitleEn:       existing.TitleEn,
		TitleUr:       existing.TitleUr,
		DescriptionEn: existing.DescriptionEn,
		DescriptionUr: existing.DescriptionUr,
		CreditEn:      existing.CreditEn,
		CreditUr:      existing.CreditUr,
		Type:          existing.Type,
		CategoryID:    existing.CategoryID,
		MediaUrl:      existing.MediaUrl,
		ThumbnailUrl:  existing.ThumbnailUrl,
		Duration:      existing.Duration,
		FileSize:      existing.FileSize,
		IsVideo:       existing.IsVideo,
		RecordedOn:    existing.RecordedOn,
	}
	if err := json.NewDecoder(body).Decode(&req); err != nil {
		return req, err
	}
	req.ID = existing.ID // never taken from the body
	if !req.RecordedOn.Valid {
		req.RecordedOn = existing.RecordedOn // a null in the body must not erase the date
	}
	return req, nil
}

// UpdateContent godoc
//	@Summary		Update content
//	@Tags			admin
//	@Accept			json
//	@Produce		json
//	@Security		BearerAuth
//	@Param			id		path		string	true	"Content UUID"
//	@Param			body	body		object	true	"Content data"
//	@Success		200		{object}	object
//	@Failure		400		{object}	errorResponse
//	@Failure		404		{object}	errorResponse
//	@Router			/admin/content/{id} [put]
func UpdateContent(pool *pgxpool.Pool) http.HandlerFunc {
	q := dbgen.New(pool)
	return func(w http.ResponseWriter, r *http.Request) {
		var id pgtype.UUID
		if err := id.Scan(chi.URLParam(r, "id")); err != nil {
			writeError(w, http.StatusBadRequest, "invalid id")
			return
		}
		existing, err := q.GetContent(r.Context(), id)
		if err != nil {
			if errors.Is(err, pgx.ErrNoRows) {
				writeError(w, http.StatusNotFound, "not found")
			} else {
				writeError(w, http.StatusInternalServerError, "internal error")
			}
			return
		}
		req, err := mergeContentUpdate(existing, r.Body)
		if err != nil {
			writeError(w, http.StatusBadRequest, "invalid body")
			return
		}
		if req.RecordedOn, err = resolveRecordedOn(req.RecordedOn, time.Now()); err != nil {
			writeError(w, http.StatusBadRequest, err.Error())
			return
		}
		if req.CreditEn != nil { // a speaker cleared on edit falls back to the default, as on upload
			req.CreditEn = speakerPtrOrDefault(req.CreditEn, defaultSpeakerEn)
		}
		if req.CreditUr != nil {
			req.CreditUr = speakerPtrOrDefault(req.CreditUr, defaultSpeakerUr)
		}
		row, err := q.UpdateContent(r.Context(), req)
		if err != nil {
			if errors.Is(err, pgx.ErrNoRows) {
				writeError(w, http.StatusNotFound, "not found")
			} else {
				writeError(w, http.StatusInternalServerError, "internal error")
			}
			return
		}
		writeJSON(w, http.StatusOK, row)
	}
}

// DeleteContent godoc
//	@Summary		Delete content
//	@Tags			admin
//	@Security		BearerAuth
//	@Param			id	path	string	true	"Content UUID"
//	@Success		204
//	@Failure		400	{object}	errorResponse
//	@Router			/admin/content/{id} [delete]
func DeleteContent(pool *pgxpool.Pool) http.HandlerFunc {
	q := dbgen.New(pool)
	return func(w http.ResponseWriter, r *http.Request) {
		var id pgtype.UUID
		if err := id.Scan(chi.URLParam(r, "id")); err != nil {
			writeError(w, http.StatusBadRequest, "invalid id")
			return
		}
		if err := q.DeleteContent(r.Context(), id); err != nil {
			writeError(w, http.StatusInternalServerError, "internal error")
			return
		}
		w.WriteHeader(http.StatusNoContent)
	}
}

// ListPendingContent godoc
//	@Summary		List recordings awaiting approval
//	@Tags			admin
//	@Produce		json
//	@Security		BearerAuth
//	@Success		200	{array}	object
//	@Router			/admin/content/pending [get]
func ListPendingContent(pool *pgxpool.Pool) http.HandlerFunc {
	q := dbgen.New(pool)
	return func(w http.ResponseWriter, r *http.Request) {
		rows, err := q.ListPendingContent(r.Context())
		if err != nil {
			writeError(w, http.StatusInternalServerError, "internal error")
			return
		}
		if rows == nil {
			rows = []dbgen.Content{}
		}
		writeJSON(w, http.StatusOK, rows)
	}
}

// ApproveContent godoc
//	@Summary		Approve a broadcast recording
//	@Description	Publishes content saved from a broadcast so listeners can see it.
//	@Tags			admin
//	@Produce		json
//	@Security		BearerAuth
//	@Param			id	path		string	true	"Content UUID"
//	@Success		200	{object}	object
//	@Failure		404	{object}	errorResponse
//	@Router			/admin/content/{id}/approve [post]
func ApproveContent(pool *pgxpool.Pool, fcmClient *fcm.Client) http.HandlerFunc {
	q := dbgen.New(pool)
	return func(w http.ResponseWriter, r *http.Request) {
		var id pgtype.UUID
		if err := id.Scan(chi.URLParam(r, "id")); err != nil {
			writeError(w, http.StatusBadRequest, "invalid id")
			return
		}
		existing, err := q.GetContent(r.Context(), id)
		if err != nil {
			if errors.Is(err, pgx.ErrNoRows) {
				writeError(w, http.StatusNotFound, "not found")
			} else {
				writeError(w, http.StatusInternalServerError, "internal error")
			}
			return
		}
		if existing.Published {
			writeJSON(w, http.StatusOK, existing) // approving twice must not alert listeners twice
			return
		}
		row, err := q.PublishContent(r.Context(), id)
		if err != nil {
			writeError(w, http.StatusInternalServerError, "internal error")
			return
		}
		writeJSON(w, http.StatusOK, row)

		if notificationEnabled(r.Context(), pool, "content_upload") {
			notifyTopic(r.Context(), fcmClient, "content_upload", "New Content", row.TitleEn)
		}
	}
}
