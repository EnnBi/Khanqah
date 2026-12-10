package handler

import (
	"errors"
	"time"

	"github.com/jackc/pgx/v5/pgtype"
)

// The community keeps India's calendar and the server runs in UTC, so "today" for a recording
// is the date in India, not the server's.
var indiaZone = time.FixedZone("IST", 5*3600+30*60)

var errRecordedOnFuture = errors.New("recorded_on cannot be in the future")

func dateOf(t time.Time) pgtype.Date {
	y, m, d := t.In(indiaZone).Date()
	return pgtype.Date{Time: time.Date(y, m, d, 0, 0, 0, 0, time.UTC), Valid: true}
}

// resolveRecordedOn fills in a missing recording date with today and rejects one that is still
// to come. Tomorrow is allowed: an admin whose phone is ahead of India picks their own today.
func resolveRecordedOn(d pgtype.Date, now time.Time) (pgtype.Date, error) {
	if !d.Valid {
		return dateOf(now), nil
	}
	if d.InfinityModifier != pgtype.Finite {
		return d, errors.New("invalid recorded_on")
	}
	if d.Time.After(dateOf(now).Time.AddDate(0, 0, 1)) {
		return d, errRecordedOnFuture
	}
	return d, nil
}
