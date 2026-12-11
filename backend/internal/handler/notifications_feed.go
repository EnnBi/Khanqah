package handler

import (
	"context"
	"encoding/json"
	"io"
	"log"
	"net/http"
	"strconv"
	"strings"
	"unicode/utf8"

	"github.com/go-chi/chi/v5"
	"github.com/jackc/pgx/v5/pgtype"
	"github.com/jackc/pgx/v5/pgxpool"

	dbgen "khanqah/api/internal/db/generated"
	"khanqah/api/internal/fcm"
	"khanqah/api/internal/middleware"
)

// The notification feed: every push that goes to all listeners is also stored, so both apps can
// show a history. Pushes still go through FCM topics; the feed is the record of them.

const (
	kindLive         = "live"
	kindLiveEnded    = "live_ended"
	kindContent      = "content"
	kindAnnouncement = "announcement"

	// Devices follow "broadcast_live" and "content_upload" (and, from the app release that adds
	// the feed, "announcements"). An announcement goes to anyone following either of the last
	// two, so people on an older app version still get it, once, and anyone who switched
	// notifications off (which drops all of them) does not.
	announceCondition = "'announcements' in topics || 'content_upload' in topics"

	maxAnnounceTitle = 80
	maxAnnounceBody  = 400
)

type pushSender interface {
	SendToTopicWithData(ctx context.Context, topic, title, body string, data map[string]string) error
	SendToConditionWithData(ctx context.Context, condition, title, body string, data map[string]string) error
}

var _ pushSender = (*fcm.Client)(nil)

type notificationStore interface {
	CreateNotification(ctx context.Context, arg dbgen.CreateNotificationParams) (dbgen.Notification, error)
}

// notice is one thing to tell listeners: what the feed keeps and what the push says.
type notice struct {
	Kind                string
	TitleEn, BodyEn     string
	TitleUr, BodyUr     string
	RefID               pgtype.UUID
	SentBy              pgtype.UUID
	PushTitle, PushBody string // what the push says; the feed keeps both languages
	Topic, Condition    string // exactly one is set
}

func (n notice) record(ctx context.Context, store notificationStore) (dbgen.Notification, error) {
	return store.CreateNotification(ctx, dbgen.CreateNotificationParams{
		Kind: n.Kind, TitleEn: n.TitleEn, BodyEn: n.BodyEn, TitleUr: n.TitleUr, BodyUr: n.BodyUr,
		RefID: n.RefID, SentBy: n.SentBy,
	})
}

// push sends n in the background, like notifyTopic: the request context ends with the handler.
func (n notice) push(ctx context.Context, sender pushSender, row dbgen.Notification) {
	ctx, cancel := context.WithTimeout(context.WithoutCancel(ctx), pushTimeout)
	data := map[string]string{"type": n.Kind}
	if row.ID.Valid {
		data["notification_id"] = uuidString(row.ID)
	}
	go func() {
		defer cancel()
		var err error
		if n.Condition != "" {
			err = sender.SendToConditionWithData(ctx, n.Condition, n.PushTitle, n.PushBody, data)
		} else {
			err = sender.SendToTopicWithData(ctx, n.Topic, n.PushTitle, n.PushBody, data)
		}
		if err != nil {
			log.Printf("fcm %s%s: %v", n.Topic, n.Condition, err)
		}
	}()
}

// announce records n in the feed and pushes it. The push goes out even when the feed write
// fails: a missed history entry is better than a missed "live now".
func announce(ctx context.Context, store notificationStore, sender pushSender, n notice) {
	row, err := n.record(ctx, store)
	if err != nil {
		log.Printf("notification feed (%s): %v", n.Kind, err)
	}
	n.push(ctx, sender, row)
}

// liveNotice is the "live now" alert for a broadcast that has just started.
func liveNotice(session dbgen.LiveSession) notice {
	n := notice{
		Kind: kindLive, Topic: "broadcast_live", RefID: session.ID,
		TitleEn: "Live Now", BodyEn: session.TitleEn + " is now live",
		TitleUr: "براہِ راست", BodyUr: session.TitleUr + " براہِ راست شروع ہو گیا ہے",
	}
	n.PushTitle, n.PushBody = n.TitleEn, n.BodyEn
	return n
}

// liveEndedNotice is the alert that a broadcast listeners were told about has finished.
func liveEndedNotice(session dbgen.LiveSession) notice {
	n := notice{
		Kind: kindLiveEnded, Topic: "broadcast_live", RefID: session.ID,
		TitleEn: "Live Ended", BodyEn: session.TitleEn + " has ended",
		TitleUr: "براہِ راست ختم", BodyUr: session.TitleUr + " ختم ہو گیا ہے",
	}
	n.PushTitle, n.PushBody = n.TitleEn, n.BodyEn
	return n
}

// contentNotice is the "new content" alert for something that has just been published.
func contentNotice(c dbgen.Content) notice {
	n := notice{
		Kind: kindContent, Topic: "content_upload", RefID: c.ID,
		TitleEn: "New Content", BodyEn: c.TitleEn,
		TitleUr: "نیا مواد", BodyUr: c.TitleUr,
	}
	n.PushTitle, n.PushBody = n.TitleEn, n.BodyEn
	return n
}

type announcementRequest struct {
	TitleEn string `json:"title_en"`
	BodyEn  string `json:"body_en"`
	TitleUr string `json:"title_ur"`
	BodyUr  string `json:"body_ur"`
}

type announcementError string

func (e announcementError) Error() string { return string(e) }

// parseAnnouncement reads and checks what an admin typed. English is required; Urdu is optional.
func parseAnnouncement(body io.Reader) (announcementRequest, error) {
	var req announcementRequest
	if err := json.NewDecoder(io.LimitReader(body, 1<<16)).Decode(&req); err != nil {
		return req, announcementError("invalid body")
	}
	req.TitleEn, req.BodyEn = strings.TrimSpace(req.TitleEn), strings.TrimSpace(req.BodyEn)
	req.TitleUr, req.BodyUr = strings.TrimSpace(req.TitleUr), strings.TrimSpace(req.BodyUr)
	if req.TitleEn == "" || req.BodyEn == "" {
		return req, announcementError("title_en and body_en are required")
	}
	for _, t := range []string{req.TitleEn, req.TitleUr} {
		if utf8.RuneCountInString(t) > maxAnnounceTitle {
			return req, announcementError("title is too long (max " + strconv.Itoa(maxAnnounceTitle) + " characters)")
		}
	}
	for _, b := range []string{req.BodyEn, req.BodyUr} {
		if utf8.RuneCountInString(b) > maxAnnounceBody {
			return req, announcementError("message is too long (max " + strconv.Itoa(maxAnnounceBody) + " characters)")
		}
	}
	return req, nil
}

// announcementNotice builds the push for an admin's announcement. The push carries both
// languages when Urdu was given, since one message reaches everyone.
func announcementNotice(req announcementRequest, sentBy pgtype.UUID) notice {
	n := notice{
		Kind: kindAnnouncement, Condition: announceCondition, SentBy: sentBy,
		TitleEn: req.TitleEn, BodyEn: req.BodyEn, TitleUr: req.TitleUr, BodyUr: req.BodyUr,
		PushTitle: req.TitleEn, PushBody: req.BodyEn,
	}
	if req.BodyUr != "" {
		n.PushBody = req.BodyEn + "\n" + req.BodyUr
	}
	return n
}

// ListNotifications godoc
//
//	@Summary		Notification history
//	@Description	Newest first. Public: it is the same for everyone.
//	@Tags			notifications
//	@Produce		json
//	@Param			limit	query	int	false	"Max results (default 30, max 100)"
//	@Param			offset	query	int	false	"Pagination offset"
//	@Success		200	{array}	object
//	@Router			/notifications [get]
func ListNotifications(pool *pgxpool.Pool) http.HandlerFunc {
	q := dbgen.New(pool)
	return func(w http.ResponseWriter, r *http.Request) {
		limit, offset := int32(30), int32(0)
		if v, err := strconv.Atoi(r.URL.Query().Get("limit")); err == nil && v > 0 {
			limit = int32(min(v, 100))
		}
		if v, err := strconv.Atoi(r.URL.Query().Get("offset")); err == nil && v >= 0 {
			offset = int32(v)
		}
		rows, err := q.ListNotifications(r.Context(), dbgen.ListNotificationsParams{Limit: limit, Offset: offset})
		if err != nil {
			log.Printf("list notifications: %v", err)
			writeError(w, http.StatusInternalServerError, "internal error")
			return
		}
		if rows == nil {
			rows = []dbgen.Notification{}
		}
		writeJSON(w, http.StatusOK, rows)
	}
}

// SendAnnouncement godoc
//
//	@Summary		Send a notification to all listeners
//	@Tags			admin
//	@Accept			json
//	@Produce		json
//	@Security		BearerAuth
//	@Param			body	body		announcementRequest	true	"Title and message"
//	@Success		201		{object}	object
//	@Failure		400		{object}	errorResponse
//	@Router			/admin/notifications/send [post]
func SendAnnouncement(pool *pgxpool.Pool, fcmClient *fcm.Client) http.HandlerFunc {
	return sendAnnouncement(dbgen.New(pool), fcmClient)
}

func sendAnnouncement(store notificationStore, sender pushSender) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		req, err := parseAnnouncement(r.Body)
		if err != nil {
			writeError(w, http.StatusBadRequest, err.Error())
			return
		}
		var sentBy pgtype.UUID
		if claims := middleware.ClaimsFromContext(r.Context()); claims != nil {
			_ = sentBy.Scan(claims.UserID)
		}
		n := announcementNotice(req, sentBy)
		row, err := n.record(r.Context(), store)
		if err != nil {
			log.Printf("send announcement: %v", err)
			// Nothing was sent: the admin can safely try again.
			writeError(w, http.StatusInternalServerError, "internal error")
			return
		}
		n.push(r.Context(), sender, row)
		writeJSON(w, http.StatusCreated, row)
	}
}

type notificationDeleter interface {
	DeleteNotification(ctx context.Context, id pgtype.UUID) (int64, error)
}

// DeleteNotification godoc
//
//	@Summary		Remove a notification from the history
//	@Description	Only removes it from the list in the apps; a push people already received stays on their phones.
//	@Tags			admin
//	@Security		BearerAuth
//	@Param			id	path	string	true	"Notification UUID"
//	@Success		204
//	@Failure		404	{object}	errorResponse
//	@Router			/admin/notifications/{id} [delete]
func DeleteNotification(pool *pgxpool.Pool) http.HandlerFunc {
	return deleteNotification(dbgen.New(pool))
}

func deleteNotification(store notificationDeleter) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		var id pgtype.UUID
		if err := id.Scan(chi.URLParam(r, "id")); err != nil {
			writeError(w, http.StatusBadRequest, "invalid id")
			return
		}
		n, err := store.DeleteNotification(r.Context(), id)
		if err != nil {
			writeError(w, http.StatusInternalServerError, "internal error")
			return
		}
		if n == 0 {
			writeError(w, http.StatusNotFound, "not found")
			return
		}
		w.WriteHeader(http.StatusNoContent)
	}
}
