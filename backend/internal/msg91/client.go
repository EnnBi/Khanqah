// Package msg91 sends and checks login OTPs through MSG91's OTP widget API. MSG91 generates,
// texts and verifies the code; this side only passes the phone number and the code through.
package msg91

import (
	"bytes"
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"strings"
	"time"
)

const defaultBase = "https://control.msg91.com/api/v5/widget"

// ErrInvalidOTP means MSG91 answered and the code is wrong, expired or unknown: the user
// should retry. Any other error is a problem reaching or using MSG91.
var ErrInvalidOTP = errors.New("msg91: invalid otp")

type Client struct {
	widgetID string
	token    string
	base     string
	http     *http.Client
}

func New(widgetID, token string) *Client {
	return &Client{
		widgetID: widgetID,
		token:    token,
		base:     defaultBase,
		http:     &http.Client{Timeout: 15 * time.Second},
	}
}

// Configured reports whether the widget credentials are set.
func (c *Client) Configured() bool { return c != nil && c.widgetID != "" && c.token != "" }

// response is MSG91's answer: always HTTP 200, with type "error" and a numeric or string code on failure.
type response struct {
	Message json.RawMessage `json:"message"`
	Type    string          `json:"type"`
	Code    json.Number     `json:"code"`
}

// Send texts an OTP to identifier (digits only, country code first, no "+") and returns the
// request id that Verify needs.
func (c *Client) Send(ctx context.Context, identifier string) (string, error) {
	res, err := c.post(ctx, "/sendOtpMobile", map[string]string{"identifier": identifier})
	if err != nil {
		return "", err
	}
	var reqID string
	if json.Unmarshal(res.Message, &reqID) != nil || reqID == "" {
		return "", errors.New("msg91: send returned no request id")
	}
	return reqID, nil
}

// Verify checks code against a request made by Send. It returns ErrInvalidOTP for a wrong,
// expired or unknown code.
func (c *Client) Verify(ctx context.Context, reqID, code string) error {
	_, err := c.post(ctx, "/verifyOtp", map[string]string{"reqId": reqID, "otp": code})
	return err
}

func (c *Client) post(ctx context.Context, path string, fields map[string]string) (*response, error) {
	fields["widgetId"] = c.widgetID
	fields["tokenAuth"] = c.token
	body, err := json.Marshal(fields)
	if err != nil {
		return nil, err
	}
	req, err := http.NewRequestWithContext(ctx, http.MethodPost, c.base+path, bytes.NewReader(body))
	if err != nil {
		return nil, err
	}
	req.Header.Set("Content-Type", "application/json")

	// MSG91 may answer with a redirect whose URL carries the widget token; the http client
	// follows it (a 302 turns the POST into a GET). Errors are unwrapped below so that URL
	// never ends up in a log line.
	resp, err := c.http.Do(req)
	if err != nil {
		var ue *url.Error
		if errors.As(err, &ue) {
			err = ue.Err
		}
		return nil, fmt.Errorf("msg91: request failed: %w", err)
	}
	defer resp.Body.Close()

	raw, err := io.ReadAll(io.LimitReader(resp.Body, 1<<16))
	if err != nil {
		return nil, fmt.Errorf("msg91: reading response: %w", err)
	}
	var res response
	if err := json.Unmarshal(raw, &res); err != nil {
		return nil, fmt.Errorf("msg91: unexpected response (HTTP %d)", resp.StatusCode)
	}
	if res.Type != "success" {
		return nil, apiError(&res)
	}
	return &res, nil
}

func apiError(res *response) error {
	var msg string
	_ = json.Unmarshal(res.Message, &msg)
	code := res.Code.String()
	// 705 "invalid otp", 709 "no request found" (expired or never sent). IPBlocked is 408.
	if code == "705" || code == "709" || (code != "408" && strings.Contains(strings.ToLower(msg), "otp")) {
		return ErrInvalidOTP
	}
	return fmt.Errorf("msg91: %s (code %s)", msg, code)
}
