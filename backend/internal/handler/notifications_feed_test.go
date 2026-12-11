package handler

import (
	"context"
	"errors"
	"net/http"
	"net/http/httptest"
	"strings"
	"sync"
	"testing"
	"time"

	"github.com/go-chi/chi/v5"
	"github.com/jackc/pgx/v5/pgtype"

	dbgen "khanqah/api/internal/db/generated"
)

type fakeFeed struct {
	rows []dbgen.CreateNotificationParams
	err  error
}

func (f *fakeFeed) CreateNotification(_ context.Context, arg dbgen.CreateNotificationParams) (dbgen.Notification, error) {
	if f.err != nil {
		return dbgen.Notification{}, f.err
	}
	f.rows = append(f.rows, arg)
	return dbgen.Notification{ID: pgtype.UUID{Bytes: [16]byte{7}, Valid: true}, Kind: arg.Kind, TitleEn: arg.TitleEn}, nil
}

type sentPush struct {
	topic, condition, title, body string
	data                          map[string]string
}

type fakePush struct {
	mu   sync.Mutex
	sent chan sentPush
}

func newFakePush() *fakePush { return &fakePush{sent: make(chan sentPush, 4)} }

func (f *fakePush) SendToTopicWithData(_ context.Context, topic, title, body string, data map[string]string) error {
	f.sent <- sentPush{topic: topic, title: title, body: body, data: data}
	return nil
}

func (f *fakePush) SendToConditionWithData(_ context.Context, cond, title, body string, data map[string]string) error {
	f.sent <- sentPush{condition: cond, title: title, body: body, data: data}
	return nil
}

func (f *fakePush) next(t *testing.T) (sentPush, bool) {
	t.Helper()
	select {
	case p := <-f.sent:
		return p, true
	case <-time.After(300 * time.Millisecond):
		return sentPush{}, false
	}
}

func TestAnnounce_RecordsAndPushesALiveAlert(t *testing.T) {
	feed, push := &fakeFeed{}, newFakePush()
	session := dbgen.LiveSession{ID: pgtype.UUID{Bytes: [16]byte{1}, Valid: true}, TitleEn: "Friday Bayan", TitleUr: "جمعہ بیان"}

	announce(context.Background(), feed, push, liveNotice(session))

	if len(feed.rows) != 1 || feed.rows[0].Kind != "live" || feed.rows[0].BodyEn != "Friday Bayan is now live" ||
		!strings.Contains(feed.rows[0].BodyUr, "جمعہ بیان") || feed.rows[0].RefID != session.ID {
		t.Errorf("feed row = %+v", feed.rows)
	}
	p, ok := push.next(t)
	if !ok || p.topic != "broadcast_live" || p.title != "Live Now" || p.body != "Friday Bayan is now live" ||
		p.data["type"] != "live" || p.data["notification_id"] == "" {
		t.Errorf("push = %+v (sent %v)", p, ok)
	}
}

// A broken history table must never swallow the alert people are waiting for.
func TestAnnounce_StillPushesWhenTheFeedWriteFails(t *testing.T) {
	feed, push := &fakeFeed{err: errors.New("db down")}, newFakePush()
	announce(context.Background(), feed, push, contentNotice(dbgen.Content{TitleEn: "New bayan"}))
	if p, ok := push.next(t); !ok || p.topic != "content_upload" || p.body != "New bayan" {
		t.Errorf("push = %+v (sent %v)", p, ok)
	}
}

func postAnnouncement(h http.HandlerFunc, body string) *httptest.ResponseRecorder {
	rec := httptest.NewRecorder()
	h(rec, httptest.NewRequest(http.MethodPost, "/admin/notifications/send", strings.NewReader(body)))
	return rec
}

func TestSendAnnouncement_PushesToEveryoneFollowingNotifications(t *testing.T) {
	feed, push := &fakeFeed{}, newFakePush()
	rec := postAnnouncement(sendAnnouncement(feed, push), `{"title_en":" Eid Mubarak ","body_en":"Majlis after Fajr","title_ur":"عید مبارک","body_ur":"مجلس بعد فجر"}`)

	if rec.Code != http.StatusCreated {
		t.Fatalf("status = %d, body %s", rec.Code, rec.Body)
	}
	if len(feed.rows) != 1 || feed.rows[0].Kind != "announcement" || feed.rows[0].TitleEn != "Eid Mubarak" || feed.rows[0].TitleUr != "عید مبارک" {
		t.Errorf("feed row = %+v", feed.rows)
	}
	p, ok := push.next(t)
	if !ok || p.condition != announceCondition || p.topic != "" || p.title != "Eid Mubarak" ||
		p.body != "Majlis after Fajr\nمجلس بعد فجر" || p.data["type"] != "announcement" {
		t.Errorf("push = %+v (sent %v)", p, ok)
	}
}

func TestSendAnnouncement_EnglishOnlyPushIsJustTheEnglish(t *testing.T) {
	push := newFakePush()
	postAnnouncement(sendAnnouncement(&fakeFeed{}, push), `{"title_en":"Notice","body_en":"No majlis today"}`)
	if p, _ := push.next(t); p.body != "No majlis today" {
		t.Errorf("body = %q", p.body)
	}
}

func TestSendAnnouncement_RejectsBadInputWithoutSending(t *testing.T) {
	long := strings.Repeat("a", maxAnnounceBody+1)
	for name, body := range map[string]string{
		"no title":       `{"body_en":"x"}`,
		"no message":     `{"title_en":"x"}`,
		"blank":          `{"title_en":"  ","body_en":"  "}`,
		"title too long": `{"title_en":"` + strings.Repeat("t", maxAnnounceTitle+1) + `","body_en":"x"}`,
		"body too long":  `{"title_en":"x","body_en":"` + long + `"}`,
		"not json":       `{nope`,
	} {
		t.Run(name, func(t *testing.T) {
			feed, push := &fakeFeed{}, newFakePush()
			rec := postAnnouncement(sendAnnouncement(feed, push), body)
			if rec.Code != http.StatusBadRequest {
				t.Errorf("status = %d, want 400", rec.Code)
			}
			if _, sent := push.next(t); sent || len(feed.rows) != 0 {
				t.Error("a rejected announcement must not be stored or sent")
			}
		})
	}
}

// If it could not be recorded nothing is sent, so the admin can retry without a duplicate push.
func TestSendAnnouncement_FeedFailureSendsNothing(t *testing.T) {
	push := newFakePush()
	rec := postAnnouncement(sendAnnouncement(&fakeFeed{err: errors.New("db down")}, push), `{"title_en":"a","body_en":"b"}`)
	if rec.Code != http.StatusInternalServerError {
		t.Errorf("status = %d, want 500", rec.Code)
	}
	if _, sent := push.next(t); sent {
		t.Error("nothing should have been pushed")
	}
}

type fakeDeleter struct {
	n   int64
	err error
}

func (f fakeDeleter) DeleteNotification(context.Context, pgtype.UUID) (int64, error) {
	return f.n, f.err
}

func deleteRequest(h http.HandlerFunc, id string) *httptest.ResponseRecorder {
	rctx := chi.NewRouteContext()
	rctx.URLParams.Add("id", id)
	req := httptest.NewRequest(http.MethodDelete, "/admin/notifications/x", nil)
	req = req.WithContext(context.WithValue(req.Context(), chi.RouteCtxKey, rctx))
	rec := httptest.NewRecorder()
	h(rec, req)
	return rec
}

func TestDeleteNotification(t *testing.T) {
	const id = "11111111-1111-1111-1111-111111111111"
	for name, tc := range map[string]struct {
		store fakeDeleter
		id    string
		want  int
	}{
		"removes it":     {fakeDeleter{n: 1}, id, http.StatusNoContent},
		"already gone":   {fakeDeleter{n: 0}, id, http.StatusNotFound},
		"bad id":         {fakeDeleter{n: 1}, "nope", http.StatusBadRequest},
		"database error": {fakeDeleter{err: errors.New("db down")}, id, http.StatusInternalServerError},
	} {
		t.Run(name, func(t *testing.T) {
			if got := deleteRequest(deleteNotification(tc.store), tc.id).Code; got != tc.want {
				t.Errorf("status = %d, want %d", got, tc.want)
			}
		})
	}
}
