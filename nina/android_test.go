package nina

import (
	"context"
	"os"
	"path/filepath"
	"testing"
)

// the android tool: only the intents it knows, each with only its own arguments
func TestAndroidIntents(t *testing.T) {
	tool := intentsTool()
	if st, _ := tool.Call(context.Background(), map[string]any{"intent": "call_now", "number": "112"}); st != "refused" {
		t.Fatalf("an intent it does not know: %s", st)
	}
	for k, keys := range intents {
		for _, a := range keys {
			if _, ok := tool.Parameters["properties"].(map[string]any)[a]; !ok {
				t.Errorf("%s: its argument %s is not in the tool's schema", k, a)
			}
		}
	}
	if _, ok := intents["dial"]; !ok || len(intents["dial"]) != 1 {
		t.Fatal("dial: the number only (it opens the dialer, never calls)")
	}
}

// her place: "lat, lon" from the app's files, anything else no forecast (never a guess)
func TestPlace(t *testing.T) {
	d := t.TempDir()
	for in, want := range map[string]string{"48.85, 2.35\n": "{lat: 48.8500, lon: 2.3500}", "-33.9 18.4": "{lat: -33.9000, lon: 18.4000}",
		"48.85": "", "north": "", "95, 2": "", "": ""} {
		p := filepath.Join(d, "place")
		os.WriteFile(p, []byte(in), 0o600)
		got, ok := place(p)
		if got != want || ok != (want != "") {
			t.Errorf("%q: %q %v, want %q", in, got, ok, want)
		}
	}
	if _, ok := place(filepath.Join(d, "none")); ok {
		t.Error("no file: a place")
	}
}
