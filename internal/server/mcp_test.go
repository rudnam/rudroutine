package server_test

import (
	"bytes"
	"encoding/json"
	"net/http"
	"strconv"
	"strings"
	"testing"
)

// mcpCall sends one JSON-RPC request to /mcp the way an MCP client does: a
// bearer token, no cookies, no Origin.
func mcpCall(t *testing.T, base, token, method string, params any) (int, map[string]any) {
	t.Helper()
	body, _ := json.Marshal(map[string]any{"jsonrpc": "2.0", "id": 1, "method": method, "params": params})
	req, _ := http.NewRequest("POST", base+"/mcp", bytes.NewReader(body))
	req.Header.Set("Content-Type", "application/json")
	req.Header.Set("Accept", "application/json, text/event-stream")
	if token != "" {
		req.Header.Set("Authorization", "Bearer "+token)
	}
	resp, err := http.DefaultClient.Do(req)
	if err != nil {
		t.Fatal(err)
	}
	defer resp.Body.Close()
	var out map[string]any
	json.NewDecoder(resp.Body).Decode(&out)
	return resp.StatusCode, out
}

// tool calls an MCP tool and returns its structured result, or its error text.
func tool(t *testing.T, base, token, name string, args any) (map[string]any, string) {
	t.Helper()
	code, out := mcpCall(t, base, token, "tools/call", map[string]any{"name": name, "arguments": args})
	if code != 200 || out["error"] != nil {
		t.Fatalf("%s: %d %v", name, code, out)
	}
	res := out["result"].(map[string]any)
	if res["isError"] == true {
		return nil, res["content"].([]any)[0].(map[string]any)["text"].(string)
	}
	return res["structuredContent"].(map[string]any), ""
}

type mcpToken struct {
	ID    int64  `json:"id"`
	Name  string `json:"name"`
	Token string `json:"token"`
}

func itoa(n int64) string { return strconv.FormatInt(n, 10) }

func TestMCP(t *testing.T) {
	ts := newTestServer(t)
	alice, bob := newClient(t, ts), newClient(t, ts)
	alice.signup("alice@example.com")
	bob.signup("bob@example.com")
	td := today(t, alice)
	morning := td.Routines[0]
	bobsItem := today(t, bob).Routines[0].Items[0]

	// Tokens are made in the app, and shown once.
	var tok mcpToken
	if code := alice.do("POST", "/api/mcp/tokens", map[string]string{"name": "Claude Desktop"}, &tok); code != 201 || !strings.HasPrefix(tok.Token, "rmcp_") {
		t.Fatalf("create token: %d %+v", code, tok)
	}
	for _, bad := range []string{"", "rmcp_nope", "not-a-token"} {
		if code, _ := mcpCall(t, ts.URL, bad, "initialize", nil); code != 401 {
			t.Errorf("token %q: %d", bad, code)
		}
	}

	code, out := mcpCall(t, ts.URL, tok.Token, "initialize", map[string]any{"protocolVersion": "2025-06-18"})
	res, _ := out["result"].(map[string]any)
	if code != 200 || res["protocolVersion"] != "2025-06-18" || !strings.Contains(res["instructions"].(string), "routines") {
		t.Fatalf("initialize: %d %v", code, out)
	}

	// get_today: the routines, with the user's settings.
	got, msg := tool(t, ts.URL, tok.Token, "get_today", map[string]any{})
	if msg != "" {
		t.Fatal(msg)
	}
	day := got["today"].(map[string]any)
	if day["day"] != td.Day || len(day["routines"].([]any)) != 2 || got["settings"].(map[string]any)["day_starts_at"] != "04:00" {
		t.Errorf("get_today: %v", got)
	}

	// set_items_done ticks, and only the user's own items.
	ids := []int64{morning.Items[0].ID, morning.Items[1].ID}
	if _, msg := tool(t, ts.URL, tok.Token, "set_items_done", map[string]any{"item_ids": ids}); msg != "" {
		t.Fatal(msg)
	}
	if after := today(t, alice).Routines[0]; !after.Items[0].Done || !after.Items[1].Done || after.Items[2].Done {
		t.Errorf("after set_items_done: %+v", after.Items)
	}
	if _, msg := tool(t, ts.URL, tok.Token, "set_items_done", map[string]any{"item_ids": []int64{bobsItem.ID}}); !strings.Contains(msg, "no such item") {
		t.Errorf("bob's item: %q", msg)
	}
	if _, msg := tool(t, ts.URL, tok.Token, "set_items_done", map[string]any{"item_ids": ids, "day": "2001-01-01"}); !strings.Contains(msg, "day must be") {
		t.Errorf("old day: %q", msg)
	}

	// set_not_today, and history counts it.
	if _, msg := tool(t, ts.URL, tok.Token, "set_not_today", map[string]any{"routine_id": td.Routines[1].ID}); msg != "" {
		t.Fatal(msg)
	}
	if !today(t, alice).Routines[1].Off {
		t.Error("evening not set aside")
	}
	hist, msg := tool(t, ts.URL, tok.Token, "get_history", map[string]any{"days": 7})
	if msg != "" || len(hist["routines"].([]any)) != 2 {
		t.Errorf("get_history: %v %q", hist, msg)
	}

	// Changing routines.
	r, msg := tool(t, ts.URL, tok.Token, "create_routine", map[string]any{"name": "Lunch", "starts_at": "12:00", "remind": true, "items": []string{"Walk", "Water"}})
	if msg != "" || r["name"] != "Lunch" || len(r["items"].([]any)) != 2 || r["nudge_at"] != "12:00" {
		t.Fatalf("create_routine: %v %q", r, msg)
	}
	lunch := int64(r["id"].(float64))
	if r, msg = tool(t, ts.URL, tok.Token, "update_routine", map[string]any{"routine_id": lunch, "starts_at": "12:30"}); msg != "" || r["nudge_at"] != "12:30" {
		t.Errorf("update_routine moving the start moves the reminder: %v %q", r, msg)
	}
	if r, msg = tool(t, ts.URL, tok.Token, "update_routine", map[string]any{"routine_id": lunch, "remind": false}); msg != "" || r["nudge_at"] != nil || r["starts_at"] != "12:30" {
		t.Errorf("update_routine: %v %q", r, msg)
	}
	if r, msg = tool(t, ts.URL, tok.Token, "add_item", map[string]any{"routine_id": lunch, "name": "Stretch"}); msg != "" || len(r["items"].([]any)) != 3 {
		t.Errorf("add_item: %v %q", r, msg)
	}
	itemIDs := func(r map[string]any) []int64 {
		var out []int64
		for _, it := range r["items"].([]any) {
			out = append(out, int64(it.(map[string]any)["id"].(float64)))
		}
		return out
	}
	// reorder_items: all of the routine's items, in their new order.
	before := itemIDs(r)
	reversed := []int64{before[2], before[1], before[0]}
	if r, msg = tool(t, ts.URL, tok.Token, "reorder_items", map[string]any{"routine_id": lunch, "item_ids": reversed}); msg != "" || itemIDs(r)[0] != reversed[0] || itemIDs(r)[2] != reversed[2] {
		t.Errorf("reorder_items: %v %q", r, msg)
	}
	if _, msg := tool(t, ts.URL, tok.Token, "reorder_items", map[string]any{"routine_id": lunch, "item_ids": reversed[:2]}); !strings.Contains(msg, "exactly") {
		t.Errorf("reorder_items, missing an item: %q", msg)
	}
	if _, msg := tool(t, ts.URL, tok.Token, "reorder_items", map[string]any{"routine_id": lunch, "item_ids": []int64{before[0], before[1], bobsItem.ID}}); !strings.Contains(msg, "exactly") {
		t.Errorf("reorder_items with bob's item: %q", msg)
	}
	bobsRoutine := today(t, bob).Routines[0]
	if _, msg := tool(t, ts.URL, tok.Token, "reorder_items", map[string]any{"routine_id": bobsRoutine.ID, "item_ids": []int64{bobsItem.ID}}); !strings.Contains(msg, "no such routine") {
		t.Errorf("reorder bob's routine: %q", msg)
	}
	if r, msg = tool(t, ts.URL, tok.Token, "reorder_items", map[string]any{"routine_id": lunch, "item_ids": before}); msg != "" {
		t.Errorf("reorder_items back: %v %q", r, msg)
	}
	walk := int64(r["items"].([]any)[0].(map[string]any)["id"].(float64))
	if _, msg := tool(t, ts.URL, tok.Token, "rename_item", map[string]any{"item_id": walk, "name": "Long walk"}); msg != "" {
		t.Errorf("rename_item: %q", msg)
	}
	if _, msg := tool(t, ts.URL, tok.Token, "remove_item", map[string]any{"item_id": walk}); msg != "" {
		t.Errorf("remove_item: %q", msg)
	}
	if _, msg := tool(t, ts.URL, tok.Token, "remove_item", map[string]any{"item_id": bobsItem.ID}); !strings.Contains(msg, "no such item") {
		t.Errorf("remove bob's item: %q", msg)
	}
	if _, msg := tool(t, ts.URL, tok.Token, "create_routine", map[string]any{"name": "x", "starts_at": "noon"}); msg == "" {
		t.Error("bad starts_at accepted")
	}
	if code, out := mcpCall(t, ts.URL, tok.Token, "tools/call", map[string]any{"name": "nope"}); code != 200 || out["error"] == nil {
		t.Errorf("unknown tool: %v", out)
	}

	// Revoking a token stops it.
	if code := alice.do("DELETE", "/api/mcp/tokens/"+itoa(tok.ID), nil, nil); code != 204 {
		t.Fatalf("delete token: %d", code)
	}
	if code, _ := mcpCall(t, ts.URL, tok.Token, "ping", nil); code != 401 {
		t.Errorf("revoked token: %d", code)
	}
}
