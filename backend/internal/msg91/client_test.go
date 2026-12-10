package msg91

import (
	"context"
	"encoding/json"
	"errors"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
)

const (
	testWidget = "widget-123"
	testToken  = "secret-token-456"
)

func newTestClient(base string) *Client {
	c := New(testWidget, testToken)
	c.base = base
	return c
}

func TestSend_PostsCredentialsAndReturnsRequestID(t *testing.T) {
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		var got map[string]string
		_ = json.NewDecoder(r.Body).Decode(&got)
		if r.Method != http.MethodPost || r.URL.Path != "/sendOtpMobile" {
			t.Errorf("request = %s %s, want POST /sendOtpMobile", r.Method, r.URL.Path)
		}
		if got["widgetId"] != testWidget || got["tokenAuth"] != testToken || got["identifier"] != "917889449921" {
			t.Errorf("body = %v", got)
		}
		_, _ = w.Write([]byte(`{"message":"req-abc","type":"success"}`))
	}))
	defer srv.Close()

	reqID, err := newTestClient(srv.URL).Send(context.Background(), "917889449921")
	if err != nil || reqID != "req-abc" {
		t.Fatalf("Send = %q, %v; want req-abc", reqID, err)
	}
}

// MSG91 answers the send call with a 302 to its widget service; the code must follow it.
func TestSend_FollowsRedirect(t *testing.T) {
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Path == "/sendOtpMobile" {
			http.Redirect(w, r, "/api/sendOtpMobile?identifier=917889449921", http.StatusFound)
			return
		}
		if r.Method != http.MethodGet {
			t.Errorf("redirect target got %s, want GET", r.Method)
		}
		_, _ = w.Write([]byte(`{"message":"req-redirected","type":"success"}`))
	}))
	defer srv.Close()

	reqID, err := newTestClient(srv.URL).Send(context.Background(), "917889449921")
	if err != nil || reqID != "req-redirected" {
		t.Fatalf("Send = %q, %v; want req-redirected", reqID, err)
	}
}

func TestVerify(t *testing.T) {
	cases := []struct {
		name    string
		reply   string
		wantErr error // nil = success
		other   bool  // any error that is not ErrInvalidOTP
	}{
		{"correct code", `{"message":"jwt-access-token","type":"success"}`, nil, false},
		{"wrong code", `{"message":"invalid otp","type":"error","code":705}`, ErrInvalidOTP, false},
		{"unknown or expired request", `{"message":"no request found","type":"error","code":709}`, ErrInvalidOTP, false},
		{"ip blocked is not the user's fault", `{"message":"IPBlocked","type":"error","code":"408"}`, nil, true},
		{"not json", `<html>bad gateway</html>`, nil, true},
	}
	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
				var got map[string]string
				_ = json.NewDecoder(r.Body).Decode(&got)
				if r.URL.Path != "/verifyOtp" || got["reqId"] != "req-abc" || got["otp"] != "123456" ||
					got["widgetId"] != testWidget || got["tokenAuth"] != testToken {
					t.Errorf("unexpected request %s %v", r.URL.Path, got)
				}
				_, _ = w.Write([]byte(tc.reply))
			}))
			defer srv.Close()

			err := newTestClient(srv.URL).Verify(context.Background(), "req-abc", "123456")
			switch {
			case tc.other:
				if err == nil || errors.Is(err, ErrInvalidOTP) {
					t.Fatalf("err = %v, want a non-ErrInvalidOTP error", err)
				}
			case !errors.Is(err, tc.wantErr):
				t.Fatalf("err = %v, want %v", err, tc.wantErr)
			}
		})
	}
}

// The redirect MSG91 sends carries the widget token in its URL, and net/http puts the URL in
// its errors. None of that may reach a log line.
func TestErrors_NeverContainTheToken(t *testing.T) {
	dead := httptest.NewServer(http.NotFoundHandler())
	deadURL := dead.URL
	dead.Close()

	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		http.Redirect(w, r, deadURL+"/api/sendOtpMobile?tokenAuth="+testToken, http.StatusFound)
	}))
	defer srv.Close()

	for name, base := range map[string]string{"after redirect": srv.URL, "unreachable": deadURL} {
		_, err := newTestClient(base).Send(context.Background(), "917889449921")
		if err == nil {
			t.Fatalf("%s: want an error", name)
		}
		if strings.Contains(err.Error(), testToken) || strings.Contains(err.Error(), "tokenAuth") {
			t.Errorf("%s: error leaks the token: %v", name, err)
		}
	}
}

func TestConfigured(t *testing.T) {
	if New("", "").Configured() || New("w", "").Configured() || New("", "t").Configured() {
		t.Error("client without both credentials must not be configured")
	}
	if !New("w", "t").Configured() {
		t.Error("client with both credentials must be configured")
	}
}
