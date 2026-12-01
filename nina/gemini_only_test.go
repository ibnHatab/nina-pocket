package nina

import (
	"os"
	"strings"
	"testing"

	"github.com/nina-ai-dev/nina-live/app"
)

// The app uses Google only, with the Gemini key (the user, 2026-12-01): no OpenRouter key is asked for, nothing it
// starts with can use one, and her narration (Gemma) is off until the person turns it on.
func TestTheAppIsGeminiOnly(t *testing.T) {
	raw, err := os.ReadFile("nina.yaml")
	if err != nil {
		t.Fatal(err)
	}
	var c app.Config
	if err := app.LoadConfig(raw, &c); err != nil {
		t.Fatal(err)
	}
	if !c.Tasks.Enabled || c.Tasks.Provider != "google" || len(c.Tasks.Fallback) == 0 {
		t.Fatalf("CONTROL: her tasks are %+v", c.Tasks)
	}
	for _, f := range c.Tasks.Fallback {
		if f.Provider != "google" {
			t.Errorf("a fallback is %s/%s", f.Provider, f.Model)
		}
	}
	if n := c.Narration; !n.Enabled || n.Provider != "google" || n.GoogleKey != c.Tasks.Key || n.Key != "" || n.RemoteModel != "" {
		t.Errorf("the narration is not Google's, with the Gemini key: %+v", n)
	}
	if n := c.Narration; n.On == nil || *n.On {
		t.Error("the narration does not start off")
	}
	src, err := os.ReadFile("persona.go")
	if err != nil {
		t.Fatal(err)
	}
	for name, text := range map[string]string{"persona.go": string(src), "nina.yaml's settings": settings(string(raw))} {
		if strings.Contains(strings.ToLower(text), "openrouter") {
			t.Errorf("%s names OpenRouter", name)
		}
	}
	if !strings.Contains(string(src), `Name: "gemini"`) {
		t.Error("CONTROL: the Gemini key is not asked for")
	}
}

// settings is a config without its comments.
func settings(y string) string {
	var out []string
	for _, l := range strings.Split(y, "\n") {
		l, _, _ = strings.Cut(l, "#")
		out = append(out, l)
	}
	return strings.Join(out, "\n")
}
