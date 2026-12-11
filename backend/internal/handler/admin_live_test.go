package handler

import "testing"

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
