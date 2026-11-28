package routine

import (
	"context"
	"math/rand/v2"
	"time"
)

// FillSample sets a new user up and fills the last days (not today) with a
// believable history: most items done most days, one that's often skipped,
// and a day set aside now and then. The demo uses it.
func FillSample(ctx context.Context, s *Store, userID int64, zone, lang string, days int, rnd *rand.Rand) error {
	st, err := s.Settings(ctx, userID, zone, lang)
	if err != nil {
		return err
	}
	rs, err := s.Routines(ctx, userID, st)
	if err != nil {
		return err
	}
	today := st.dayOf(time.Now())
	for back := days; back >= 1; back-- {
		day := today.AddDate(0, 0, -back)
		for _, r := range rs {
			if rnd.IntN(14) == 0 {
				if err := s.SetOff(ctx, userID, r.ID, day, true); err != nil {
					return err
				}
				continue
			}
			for i, it := range r.Items {
				chance := 90
				if i == 2 { // the third item (stretching, in the starting routines) is the hard one
					chance = 55
				}
				if rnd.IntN(100) < chance {
					if err := s.SetCheck(ctx, userID, it.ID, day, true); err != nil {
						return err
					}
				}
			}
		}
	}
	return nil
}
