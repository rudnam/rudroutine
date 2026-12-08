package server_test

import (
	"net/url"
	"strings"
	"testing"
)

// signInClient goes through the OAuth flow for a client asking for scope,
// as alice, and returns its token response.
func signInClient(t *testing.T, base string, alice *client, name, scope string) map[string]any {
	t.Helper()
	callback := "https://" + strings.ToLower(name) + ".example/callback"
	_, as := oauthPost(t, base+"/oauth/register", map[string]any{"client_name": name, "redirect_uris": []string{callback}})
	clientID := as["client_id"].(string)
	verifier := strings.Repeat("r", 50)
	resp, err := noRedirects.Get(base + "/oauth/authorize?" + url.Values{"response_type": {"code"}, "client_id": {clientID},
		"redirect_uri": {callback}, "code_challenge": {pkce(verifier)}, "code_challenge_method": {"S256"}, "scope": {scope}}.Encode())
	if err != nil {
		t.Fatal(err)
	}
	resp.Body.Close()
	page, _ := url.ParseQuery(strings.TrimPrefix(resp.Header.Get("Location"), "/app/#/connect?"))
	var decided map[string]string
	alice.do("POST", "/api/mcp/authorize", map[string]any{"client_id": clientID, "redirect_uri": callback,
		"code_challenge": pkce(verifier), "scope": page.Get("scope"), "allow": true}, &decided)
	back, _ := url.Parse(decided["redirect_to"])
	code, tokens := oauthPost(t, base+"/oauth/token", url.Values{"grant_type": {"authorization_code"}, "client_id": {clientID},
		"code": {back.Query().Get("code")}, "code_verifier": {verifier}, "redirect_uri": {callback}})
	if code != 200 || tokens["access_token"] == nil {
		t.Fatalf("exchange: %d %v", code, tokens)
	}
	return tokens
}

// A client that asks for scope=read gets a connection that can call read
// tools only.
func TestMCPReadOnly(t *testing.T) {
	ts := newTestServer(t)
	alice := newClient(t, ts)
	alice.signup("alice@example.com")
	item := today(t, alice).Routines[0].Items[0]

	tokens := signInClient(t, ts.URL, alice, "Dash", "read")
	access := tokens["access_token"].(string)
	if tokens["scope"] != "read" {
		t.Errorf("scope %v", tokens["scope"])
	}
	_, out := mcpCall(t, ts.URL, access, "tools/list", nil)
	names := map[string]bool{}
	for _, tl := range out["result"].(map[string]any)["tools"].([]any) {
		names[tl.(map[string]any)["name"].(string)] = true
	}
	if !names["get_today"] || !names["get_history"] || names["set_items_done"] || names["remove_item"] || names["reorder_items"] {
		t.Errorf("read-only tools: %v", names)
	}
	if _, msg := tool(t, ts.URL, access, "set_items_done", map[string]any{"item_ids": []int64{item.ID}}); !strings.Contains(msg, "read-only") {
		t.Errorf("write through a read-only token: %q", msg)
	}
	r := today(t, alice).Routines[0]
	if _, msg := tool(t, ts.URL, access, "reorder_items", map[string]any{"routine_id": r.ID, "item_ids": []int64{r.Items[1].ID, r.Items[0].ID, r.Items[2].ID}}); !strings.Contains(msg, "read-only") {
		t.Errorf("reorder through a read-only token: %q", msg)
	}
	if today(t, alice).Routines[0].Items[0].Done {
		t.Fatal("the read-only token ticked an item")
	}
	var list []struct {
		ReadOnly bool `json:"read_only"`
	}
	if alice.do("GET", "/api/mcp/tokens", nil, &list); len(list) != 1 || !list[0].ReadOnly {
		t.Errorf("tokens %+v", list)
	}
}

// A client that asks for every scope the metadata lists ("routine read")
// gets full access; "read" alone is what makes a connection read-only.
func TestMCPAllScopesIsFullAccess(t *testing.T) {
	ts := newTestServer(t)
	alice := newClient(t, ts)
	alice.signup("alice@example.com")
	item := today(t, alice).Routines[0].Items[0]
	tokens := signInClient(t, ts.URL, alice, "Gemini", "routine read")
	if tokens["scope"] != nil {
		t.Errorf("scope %v", tokens["scope"])
	}
	if _, msg := tool(t, ts.URL, tokens["access_token"].(string), "set_items_done", map[string]any{"item_ids": []int64{item.ID}}); msg != "" {
		t.Errorf("full access: %q", msg)
	}
}
