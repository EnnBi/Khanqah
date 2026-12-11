package handler

import (
	"context"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"

	"github.com/go-chi/chi/v5"
	"github.com/jackc/pgx/v5/pgtype"

	dbgen "khanqah/api/internal/db/generated"
)

func TestWantsLiveNotification(t *testing.T) {
	yes, no := true, false
	cases := []struct {
		name   string
		notify *bool
		want   bool
	}{
		{"app that predates the choice sends nothing", nil, true},
		{"admin wants listeners alerted", &yes, true},
		{"admin starts quietly", &no, false},
	}
	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			if got := wantsLiveNotification(tc.notify); got != tc.want {
				t.Errorf("wantsLiveNotification = %v, want %v", got, tc.want)
			}
		})
	}
}

type fakeEnder struct {
	*fakeFeed
	session dbgen.LiveSession
	ended   int
}

func (f *fakeEnder) GetLiveSessionByID(_ context.Context, _ pgtype.UUID) (dbgen.LiveSession, error) {
	return f.session, nil
}

func (f *fakeEnder) EndLiveSession(_ context.Context, _ pgtype.UUID) (dbgen.LiveSession, error) {
	f.ended++
	f.session.Status = dbgen.LiveSessionStatusEnded
	return f.session, nil
}

func endRequest(t *testing.T, h http.HandlerFunc) *httptest.ResponseRecorder {
	t.Helper()
	rctx := chi.NewRouteContext()
	rctx.URLParams.Add("id", "11111111-1111-1111-1111-111111111111")
	req := httptest.NewRequest(http.MethodPost, "/admin/live/end/x", nil)
	req = req.WithContext(context.WithValue(req.Context(), chi.RouteCtxKey, rctx))
	rec := httptest.NewRecorder()
	h(rec, req)
	return rec
}

func liveSessionFor(notified bool) dbgen.LiveSession {
	return dbgen.LiveSession{
		ID: pgtype.UUID{Bytes: [16]byte{9}, Valid: true}, TitleEn: "Friday Bayan", TitleUr: "جمعہ بیان",
		Status: dbgen.LiveSessionStatusLive, Notified: notified,
	}
}

func always(context.Context) bool { return true }

func TestEndLive_AlertsListenersWhoWereTold(t *testing.T) {
	ender, push := &fakeEnder{fakeFeed: &fakeFeed{}, session: liveSessionFor(true)}, newFakePush()
	if rec := endRequest(t, endLiveSession(ender, push, always)); rec.Code != http.StatusOK {
		t.Fatalf("status = %d", rec.Code)
	}
	p, ok := push.next(t)
	if !ok || p.topic != "broadcast_live" || p.title != "Live Ended" || p.body != "Friday Bayan has ended" || p.data["type"] != "live_ended" {
		t.Errorf("push = %+v (sent %v)", p, ok)
	}
	if len(ender.rows) != 1 || ender.rows[0].Kind != "live_ended" || !strings.Contains(ender.rows[0].BodyUr, "جمعہ بیان") {
		t.Errorf("feed rows = %+v", ender.rows)
	}
}

// A broadcast that started quietly ends quietly.
func TestEndLive_SilentWhenTheStartWasSilent(t *testing.T) {
	ender, push := &fakeEnder{fakeFeed: &fakeFeed{}, session: liveSessionFor(false)}, newFakePush()
	endRequest(t, endLiveSession(ender, push, always))
	if _, sent := push.next(t); sent || len(ender.rows) != 0 {
		t.Error("nothing should be sent or stored")
	}
	if ender.ended != 1 {
		t.Errorf("session must still be ended, ended = %d", ender.ended)
	}
}

func TestEndLive_RespectsTheGlobalSwitch(t *testing.T) {
	ender, push := &fakeEnder{fakeFeed: &fakeFeed{}, session: liveSessionFor(true)}, newFakePush()
	endRequest(t, endLiveSession(ender, push, func(context.Context) bool { return false }))
	if _, sent := push.next(t); sent {
		t.Error("alerts are switched off, nothing should be sent")
	}
}

// The admin app retries ending when its connection is poor, so a second call must not alert again.
func TestEndLive_EndingTwiceAlertsOnce(t *testing.T) {
	ender, push := &fakeEnder{fakeFeed: &fakeFeed{}, session: liveSessionFor(true)}, newFakePush()
	h := endLiveSession(ender, push, always)
	endRequest(t, h)
	rec := endRequest(t, h)
	if rec.Code != http.StatusOK {
		t.Fatalf("second end: status = %d", rec.Code)
	}
	push.next(t) // the first alert
	if _, again := push.next(t); again || len(ender.rows) != 1 || ender.ended != 1 {
		t.Errorf("second end alerted again: rows %d, ended %d", len(ender.rows), ender.ended)
	}
}
