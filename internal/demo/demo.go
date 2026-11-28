// Package demo fills a visitor's throwaway demo account with sample data,
// so they can see the app as it looks in use without making an account
// (DEMO, README.md). The account itself (no password, deleted after a day)
// is internal/account's; see its demo.go.
package demo

import (
	"context"
	"math/rand/v2"
	"time"

	"github.com/rudnam/rudroutine/internal/routine"
)

// Filler returns the function that fills a new demo account, in lang ("en"
// or "ja"): the starting routines, and four weeks of mostly kept days.
// zone is the visitor's time zone.
func Filler(st *routine.Store) func(ctx context.Context, userID int64, lang string, zone *time.Location) error {
	return func(ctx context.Context, userID int64, lang string, zone *time.Location) error {
		return routine.FillSample(ctx, st, userID, zone.String(), lang, 28, rand.New(rand.NewPCG(uint64(userID), 7)))
	}
}
