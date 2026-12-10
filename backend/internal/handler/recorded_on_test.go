package handler

import (
	"net/url"
	"strings"
	"testing"
	"time"

	"github.com/jackc/pgx/v5/pgtype"
)

func day(y int, m time.Month, d int) pgtype.Date {
	return pgtype.Date{Time: time.Date(y, m, d, 0, 0, 0, 0, time.UTC), Valid: true}
}

func TestResolveRecordedOn(t *testing.T) {
	// 20:00 UTC on 10 Dec is 01:30 on 11 Dec in India: "today" is the 11th.
	now := time.Date(2026, 12, 10, 20, 0, 0, 0, time.UTC)

	got, err := resolveRecordedOn(pgtype.Date{}, now)
	if err != nil || got != day(2026, 12, 11) {
		t.Errorf("unset = %v, %v; want today in India (11 Dec)", got.Time, err)
	}
	for name, d := range map[string]pgtype.Date{
		"today":     day(2026, 12, 11),
		"tomorrow":  day(2026, 12, 12), // a phone ahead of India
		"yesterday": day(2026, 12, 10),
		"years ago": day(2019, 3, 7),
	} {
		if got, err := resolveRecordedOn(d, now); err != nil || got != d {
			t.Errorf("%s: got %v, %v; want it accepted unchanged", name, got.Time, err)
		}
	}
	if _, err := resolveRecordedOn(day(2026, 12, 13), now); err != errRecordedOnFuture {
		t.Errorf("two days ahead: err = %v, want errRecordedOnFuture", err)
	}
	if _, err := resolveRecordedOn(pgtype.Date{Valid: true, InfinityModifier: pgtype.Infinity}, now); err == nil {
		t.Error("infinity must be rejected")
	}
}

func TestMergeContentUpdate_RecordedOn(t *testing.T) {
	existing := existingContent()
	existing.RecordedOn = day(2025, 6, 1)

	t.Run("left alone when the body does not mention it", func(t *testing.T) {
		got, err := mergeContentUpdate(existing, strings.NewReader(`{"title_en":"New"}`))
		if err != nil || got.RecordedOn != day(2025, 6, 1) {
			t.Errorf("got %v, %v; want 2025-06-01 kept", got.RecordedOn.Time, err)
		}
	})
	t.Run("changed when sent", func(t *testing.T) {
		got, err := mergeContentUpdate(existing, strings.NewReader(`{"recorded_on":"2024-01-15"}`))
		if err != nil || got.RecordedOn != day(2024, 1, 15) {
			t.Errorf("got %v, %v; want 2024-01-15", got.RecordedOn.Time, err)
		}
	})
	t.Run("a null does not erase it", func(t *testing.T) {
		got, err := mergeContentUpdate(existing, strings.NewReader(`{"recorded_on":null}`))
		if err != nil || got.RecordedOn != day(2025, 6, 1) {
			t.Errorf("got %v, %v; want 2025-06-01 kept", got.RecordedOn.Time, err)
		}
	})
	t.Run("a malformed date is a bad request", func(t *testing.T) {
		if _, err := mergeContentUpdate(existing, strings.NewReader(`{"recorded_on":"last tuesday"}`)); err == nil {
			t.Error("want an error")
		}
	})
}

func TestParseContentSearch_Sort(t *testing.T) {
	for query, wantOldest := range map[string]bool{"": false, "sort=newest": false, "sort=oldest": true} {
		v, _ := url.ParseQuery(query)
		s, err := parseContentSearch(v)
		if err != nil || s.Oldest != wantOldest {
			t.Errorf("%q: Oldest = %v, err = %v; want %v", query, s.Oldest, err, wantOldest)
		}
	}
	v, _ := url.ParseQuery("sort=sideways")
	if _, err := parseContentSearch(v); err == nil {
		t.Error("an unknown sort must be rejected")
	}
}

func TestHasSearchParams_SortAloneUsesTheSearchPath(t *testing.T) {
	// The plain list queries only know newest first; sort has to go through SearchContent.
	for query, want := range map[string]bool{"": false, "type=bayan": false, "sort=oldest": true, "q=x": true} {
		v, _ := url.ParseQuery(query)
		if got := hasSearchParams(v); got != want {
			t.Errorf("%q: hasSearchParams = %v, want %v", query, got, want)
		}
	}
}
