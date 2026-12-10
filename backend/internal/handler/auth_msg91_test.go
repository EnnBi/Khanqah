package handler

import (
	"context"
	"encoding/json"
	"errors"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"

	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgtype"

	dbgen "khanqah/api/internal/db/generated"
	"khanqah/api/internal/msg91"
)

// fakeMSG91 stands in for MSG91: it accepts one code, and can be made to fail.
type fakeMSG91 struct {
	sendErr   error
	verifyErr error // when set, returned for every Verify
	goodCode  string
	sent      []string // identifiers texted
	verified  []string // request ids checked
	nextReqID string
}

func (f *fakeMSG91) Send(_ context.Context, identifier string) (string, error) {
	if f.sendErr != nil {
		return "", f.sendErr
	}
	f.sent = append(f.sent, identifier)
	return f.nextReqID, nil
}

func (f *fakeMSG91) Verify(_ context.Context, reqID, code string) error {
	f.verified = append(f.verified, reqID)
	if f.verifyErr != nil {
		return f.verifyErr
	}
	if code != f.goodCode {
		return msg91.ErrInvalidOTP
	}
	return nil
}

// fakeStore is the slice of the database the OTP handlers use, held in memory.
type fakeStore struct {
	otps    []*dbgen.Otp
	users   map[string]dbgen.User
	refresh int
	nextID  byte
}

func newFakeStore() *fakeStore { return &fakeStore{users: map[string]dbgen.User{}} }

func (s *fakeStore) id() pgtype.UUID {
	s.nextID++
	return pgtype.UUID{Bytes: [16]byte{15: s.nextID}, Valid: true}
}

func (s *fakeStore) CountRecentOTPsByPhone(_ context.Context, phone string) (int64, error) {
	var n int64
	for _, o := range s.otps {
		if o.Phone == phone {
			n++
		}
	}
	return n, nil
}

func (s *fakeStore) CreateOTP(_ context.Context, a dbgen.CreateOTPParams) (dbgen.Otp, error) {
	o := &dbgen.Otp{ID: s.id(), Phone: a.Phone, OtpHash: a.OtpHash, ExpiresAt: a.ExpiresAt}
	s.otps = append(s.otps, o)
	return *o, nil
}

func (s *fakeStore) GetLatestOTPByPhone(_ context.Context, phone string) (dbgen.Otp, error) {
	for i := len(s.otps) - 1; i >= 0; i-- {
		if o := s.otps[i]; o.Phone == phone && !o.Used {
			return *o, nil
		}
	}
	return dbgen.Otp{}, pgx.ErrNoRows
}

func (s *fakeStore) IncrementOTPAttempts(_ context.Context, id pgtype.UUID) (dbgen.Otp, error) {
	for _, o := range s.otps {
		if o.ID == id {
			o.Attempts++
			return *o, nil
		}
	}
	return dbgen.Otp{}, pgx.ErrNoRows
}

func (s *fakeStore) MarkOTPUsed(_ context.Context, id pgtype.UUID) error {
	for _, o := range s.otps {
		if o.ID == id {
			o.Used = true
		}
	}
	return nil
}

func (s *fakeStore) GetUserByPhone(_ context.Context, phone string) (dbgen.User, error) {
	if u, ok := s.users[phone]; ok {
		return u, nil
	}
	return dbgen.User{}, pgx.ErrNoRows
}

func (s *fakeStore) CreateUser(_ context.Context, a dbgen.CreateUserParams) (dbgen.User, error) {
	u := dbgen.User{ID: s.id(), Phone: a.Phone, DisplayName: a.DisplayName, Role: dbgen.UserRoleListener}
	s.users[a.Phone] = u
	return u, nil
}

func (s *fakeStore) UpdateUserRole(_ context.Context, a dbgen.UpdateUserRoleParams) (dbgen.User, error) {
	for phone, u := range s.users {
		if u.ID == a.ID {
			u.Role = a.Role
			s.users[phone] = u
			return u, nil
		}
	}
	return dbgen.User{}, pgx.ErrNoRows
}

func (s *fakeStore) CreateRefreshToken(_ context.Context, _ dbgen.CreateRefreshTokenParams) (dbgen.RefreshToken, error) {
	s.refresh++
	return dbgen.RefreshToken{ID: s.id()}, nil
}

func post(h http.HandlerFunc, body string) *httptest.ResponseRecorder {
	rec := httptest.NewRecorder()
	h(rec, httptest.NewRequest(http.MethodPost, "/", strings.NewReader(body)))
	return rec
}

func TestCanonicalPhone(t *testing.T) {
	cases := []struct {
		in   string
		want string
		ok   bool
	}{
		{"+917889449921", "+917889449921", true},
		{"917889449921", "+917889449921", true},
		{"+91 78894-49921", "+917889449921", true},
		{"7889449921", "+917889449921", true}, // bare Indian number
		{"+14155550123", "+14155550123", true},
		{"+4420712345678", "+4420712345678", true},
		{"12345", "", false},
		{"", "", false},
		{"+1234567890123456", "", false},
	}
	for _, c := range cases {
		got, ok := canonicalPhone(c.in)
		if got != c.want || ok != c.ok {
			t.Errorf("canonicalPhone(%q) = %q, %v; want %q, %v", c.in, got, ok, c.want, c.ok)
		}
	}
}

func TestSend_TextsTheNumberAndRemembersTheRequest(t *testing.T) {
	store, sms := newFakeStore(), &fakeMSG91{nextReqID: "req-1"}
	rec := post(sendOTPMSG91(store, sms, true), `{"phone":"+917889449921"}`)

	if rec.Code != http.StatusOK {
		t.Fatalf("status = %d, body %s", rec.Code, rec.Body)
	}
	if len(sms.sent) != 1 || sms.sent[0] != "917889449921" {
		t.Errorf("MSG91 was given %v, want [917889449921] (digits, no +)", sms.sent)
	}
	if len(store.otps) != 1 || store.otps[0].Phone != "+917889449921" || store.otps[0].OtpHash != "req-1" {
		t.Errorf("stored %+v, want the request id kept under the canonical phone", store.otps)
	}
}

func TestSend_Refusals(t *testing.T) {
	t.Run("not configured", func(t *testing.T) {
		store, sms := newFakeStore(), &fakeMSG91{}
		if rec := post(sendOTPMSG91(store, sms, false), `{"phone":"+917889449921"}`); rec.Code != http.StatusServiceUnavailable {
			t.Errorf("status = %d, want 503", rec.Code)
		}
		if len(sms.sent) != 0 {
			t.Error("an SMS was sent")
		}
	})
	t.Run("bad phone", func(t *testing.T) {
		store, sms := newFakeStore(), &fakeMSG91{}
		for _, body := range []string{`{"phone":"123"}`, `{}`, `nope`} {
			if rec := post(sendOTPMSG91(store, sms, true), body); rec.Code != http.StatusBadRequest {
				t.Errorf("%s: status = %d, want 400", body, rec.Code)
			}
		}
		if len(sms.sent) != 0 {
			t.Error("an SMS was sent")
		}
	})
	t.Run("fourth request in a row", func(t *testing.T) {
		store, sms := newFakeStore(), &fakeMSG91{nextReqID: "r"}
		h := sendOTPMSG91(store, sms, true)
		// The same number spelled three ways still counts as one number.
		for _, p := range []string{"+917889449921", "917889449921", "7889449921"} {
			if rec := post(h, `{"phone":"`+p+`"}`); rec.Code != http.StatusOK {
				t.Fatalf("%s: status = %d", p, rec.Code)
			}
		}
		if rec := post(h, `{"phone":"+91 78894 49921"}`); rec.Code != http.StatusTooManyRequests {
			t.Errorf("status = %d, want 429", rec.Code)
		}
		if len(sms.sent) != 3 {
			t.Errorf("%d SMS sent, want 3", len(sms.sent))
		}
	})
	t.Run("MSG91 down", func(t *testing.T) {
		store, sms := newFakeStore(), &fakeMSG91{sendErr: errors.New("msg91: IPBlocked (code 408)")}
		if rec := post(sendOTPMSG91(store, sms, true), `{"phone":"+917889449921"}`); rec.Code != http.StatusBadGateway {
			t.Errorf("status = %d, want 502", rec.Code)
		}
		if len(store.otps) != 0 {
			t.Error("a failed send must not use up one of the user's 3 tries")
		}
	})
}

func sentCode(t *testing.T, store *fakeStore, sms *fakeMSG91, phone string) {
	t.Helper()
	if rec := post(sendOTPMSG91(store, sms, true), `{"phone":"`+phone+`"}`); rec.Code != http.StatusOK {
		t.Fatalf("send: status = %d", rec.Code)
	}
}

func TestVerify_CorrectCodeSignsTheUserIn(t *testing.T) {
	store, sms := newFakeStore(), &fakeMSG91{nextReqID: "req-1", goodCode: "262044"}
	sentCode(t, store, sms, "+917889449921")

	rec := post(verifyOTPMSG91(store, sms, true, "secret", ""), `{"phone":"7889449921","otp":"262044","name":"Nadym"}`)
	if rec.Code != http.StatusOK {
		t.Fatalf("status = %d, body %s", rec.Code, rec.Body)
	}
	var got map[string]string
	_ = json.Unmarshal(rec.Body.Bytes(), &got)
	if got["access_token"] == "" || got["refresh_token"] == "" || got["role"] != "listener" || got["display_name"] != "Nadym" {
		t.Errorf("response = %v", got)
	}
	if _, ok := store.users["+917889449921"]; !ok || len(store.users) != 1 {
		t.Errorf("users = %v, want one account under the canonical phone however the number was typed", store.users)
	}
	if len(sms.verified) != 1 || sms.verified[0] != "req-1" {
		t.Errorf("MSG91 checked %v, want the request made for this phone", sms.verified)
	}
	if !store.otps[0].Used {
		t.Error("the request was not marked used")
	}
}

func TestVerify_ReusedCodeIsRefused(t *testing.T) {
	store, sms := newFakeStore(), &fakeMSG91{nextReqID: "req-1", goodCode: "262044"}
	sentCode(t, store, sms, "+917889449921")
	h := verifyOTPMSG91(store, sms, true, "secret", "")
	body := `{"phone":"+917889449921","otp":"262044"}`
	if rec := post(h, body); rec.Code != http.StatusOK {
		t.Fatalf("first use: status = %d", rec.Code)
	}
	if rec := post(h, body); rec.Code != http.StatusUnauthorized {
		t.Errorf("second use: status = %d, want 401", rec.Code)
	}
}

func TestVerify_WrongCodeSpendsAnAttemptThenLocks(t *testing.T) {
	store, sms := newFakeStore(), &fakeMSG91{nextReqID: "req-1", goodCode: "262044"}
	sentCode(t, store, sms, "+917889449921")
	h := verifyOTPMSG91(store, sms, true, "secret", "")

	for i := 0; i < otpMaxBadGuesses; i++ {
		if rec := post(h, `{"phone":"+917889449921","otp":"000000"}`); rec.Code != http.StatusUnauthorized {
			t.Fatalf("guess %d: status = %d, want 401", i+1, rec.Code)
		}
	}
	checked := len(sms.verified)
	// Even the right code is refused now, and MSG91 is not asked again.
	if rec := post(h, `{"phone":"+917889449921","otp":"262044"}`); rec.Code != http.StatusUnauthorized {
		t.Errorf("after lock-out: status = %d, want 401", rec.Code)
	}
	if len(sms.verified) != checked {
		t.Error("MSG91 was still asked after the attempts ran out")
	}
	if len(store.users) != 0 {
		t.Error("a user was created without a correct code")
	}
}

func TestVerify_OtherPhonesCodeDoesNotWork(t *testing.T) {
	store, sms := newFakeStore(), &fakeMSG91{nextReqID: "req-1", goodCode: "262044"}
	sentCode(t, store, sms, "+917889449921")

	// Someone who never asked for a code for this number cannot sign in as it.
	rec := post(verifyOTPMSG91(store, sms, true, "secret", ""), `{"phone":"+919999999999","otp":"262044"}`)
	if rec.Code != http.StatusUnauthorized {
		t.Errorf("status = %d, want 401", rec.Code)
	}
	if len(sms.verified) != 0 || len(store.users) != 0 {
		t.Error("MSG91 was asked, or a user was created, for a number with no pending code")
	}
}

func TestVerify_MSG91OutageDoesNotSpendAnAttempt(t *testing.T) {
	store, sms := newFakeStore(), &fakeMSG91{nextReqID: "req-1", verifyErr: errors.New("msg91: request failed")}
	sentCode(t, store, sms, "+917889449921")

	rec := post(verifyOTPMSG91(store, sms, true, "secret", ""), `{"phone":"+917889449921","otp":"262044"}`)
	if rec.Code != http.StatusBadGateway {
		t.Errorf("status = %d, want 502", rec.Code)
	}
	if store.otps[0].Attempts != 0 {
		t.Errorf("attempts = %d, want 0", store.otps[0].Attempts)
	}
}

func TestVerify_NotConfiguredAndBadInput(t *testing.T) {
	store, sms := newFakeStore(), &fakeMSG91{}
	if rec := post(verifyOTPMSG91(store, sms, false, "s", ""), `{"phone":"+917889449921","otp":"262044"}`); rec.Code != http.StatusServiceUnavailable {
		t.Errorf("not configured: status = %d, want 503", rec.Code)
	}
	h := verifyOTPMSG91(store, sms, true, "s", "")
	for _, body := range []string{`{"phone":"+917889449921"}`, `{"phone":"+917889449921","otp":"abcdef"}`, `{"phone":"12","otp":"123456"}`} {
		if rec := post(h, body); rec.Code != http.StatusBadRequest {
			t.Errorf("%s: status = %d, want 400", body, rec.Code)
		}
	}
}

func TestVerify_PinnedShaykhPhoneGetsTheShaykhRole(t *testing.T) {
	store, sms := newFakeStore(), &fakeMSG91{nextReqID: "req-1", goodCode: "262044"}
	sentCode(t, store, sms, "+917889449921")

	rec := post(verifyOTPMSG91(store, sms, true, "secret", "+917889449921"), `{"phone":"7889449921","otp":"262044"}`)
	if rec.Code != http.StatusOK {
		t.Fatalf("status = %d", rec.Code)
	}
	if role := store.users["+917889449921"].Role; role != dbgen.UserRoleShaykh {
		t.Errorf("role = %q, want shaykh", role)
	}
}
