// Command seed fills an account with sample data through the API, so a
// preview has something on its screens. preview.sh runs it against its fresh
// database:
//
//	go run ./e2e/seed -url http://server:8080 -email preview@example.com -password preview-password
//
// It goes through the API, as a user would, so it needs no access to the
// database and keeps working as the schema changes: the starting routines,
// and four weeks of mostly kept days (today is left for you to tick).
package main

import (
	"bytes"
	"encoding/json"
	"flag"
	"fmt"
	"io"
	"log"
	"math/rand/v2"
	"net/http"
	"net/http/cookiejar"
	"time"
)

type today struct {
	Day      string `json:"day"`
	Routines []struct {
		ID    int64 `json:"id"`
		Items []struct {
			ID int64 `json:"id"`
		} `json:"items"`
	} `json:"routines"`
}

func main() {
	base := flag.String("url", "http://localhost:8080", "the app's address")
	email := flag.String("email", "preview@example.com", "account to fill")
	password := flag.String("password", "preview-password", "its password")
	zone := flag.String("zone", "Asia/Tokyo", "the account's time zone")
	flag.Parse()

	jar, _ := cookiejar.New(nil)
	c := &client{base: *base, zone: *zone, http: &http.Client{Jar: jar, Timeout: 30 * time.Second}}
	c.must("POST", "/api/login", map[string]string{"email": *email, "password": *password}, nil)
	var t today
	c.must("GET", "/api/today", nil, &t)
	day, err := time.Parse("2006-01-02", t.Day)
	if err != nil {
		log.Fatal(err)
	}
	rnd := rand.New(rand.NewPCG(1, 2))
	ticks := 0
	for back := 28; back >= 1; back-- {
		d := day.AddDate(0, 0, -back).Format("2006-01-02")
		for _, r := range t.Routines {
			if rnd.IntN(14) == 0 {
				c.must("PUT", "/api/days-off", map[string]any{"routine_id": r.ID, "day": d, "off": true}, nil)
				continue
			}
			for i, it := range r.Items {
				chance := 90
				if i == 2 {
					chance = 55
				}
				if rnd.IntN(100) < chance {
					c.must("PUT", "/api/checks", map[string]any{"item_id": it.ID, "day": d, "done": true}, nil)
					ticks++
				}
			}
		}
	}
	fmt.Printf("Ticked %d items over 28 days for %s\n", ticks, *email)
}

type client struct {
	base, zone string
	http       *http.Client
}

// must sends body as JSON, decodes the answer into out (if not nil), and
// stops the program on anything but a 2xx. The Origin header passes the
// app's cross-site check, as a browser's would.
func (c *client) must(method, path string, body, out any) {
	var r io.Reader
	if body != nil {
		b, err := json.Marshal(body)
		if err != nil {
			log.Fatal(err)
		}
		r = bytes.NewReader(b)
	}
	req, err := http.NewRequest(method, c.base+path, r)
	if err != nil {
		log.Fatal(err)
	}
	req.Header.Set("Content-Type", "application/json")
	req.Header.Set("Origin", c.base)
	req.Header.Set("X-Time-Zone", c.zone)
	res, err := c.http.Do(req)
	if err != nil {
		log.Fatal(err)
	}
	defer res.Body.Close()
	if res.StatusCode/100 != 2 {
		var e struct{ Error string }
		_ = json.NewDecoder(res.Body).Decode(&e)
		log.Fatalf("%s %s: %s %s", method, path, res.Status, e.Error)
	}
	if out != nil {
		if err := json.NewDecoder(res.Body).Decode(out); err != nil {
			log.Fatal(err)
		}
	}
}
