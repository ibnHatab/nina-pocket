package nina

import (
	"context"
	"fmt"
	"os"
	"path/filepath"
	"strconv"
	"strings"

	"github.com/nina-ai-dev/fsttm-live/pkg/dialogue"
	fmobile "github.com/nina-ai-dev/fsttm-live/pkg/mobile"
	_ "github.com/nina-ai-dev/nina-google-plugin/binding" // her Google Services plugin (registers google-services): the setup's Google steps, her Google backends
	_ "github.com/nina-ai-dev/nina-ha-plugin/binding"     // her Home Assistant plugin (registers home-assistant): the home, once installed with its address and token
	"github.com/nina-ai-dev/nina-live/app"
	"github.com/nina-ai-dev/nina-live/tasks"
)

func init() {
	fmobile.SetPersona(start)
	// her place, typed on the app's start page when missing (kept in its private files). Her keys are not typed (PROTOTYPE
	// s-5621d2ba): with none she starts in her setup mode, and her guided setup (Google's sign-in, then her two Gemini keys
	// made in the person's own projects) is what the app shows
	fmobile.SetKeys(fmobile.Key{Name: "place", Label: "Her place for the weather: latitude, longitude (e.g. 48.85, 2.35)", Path: placeFile, Optional: true})
	fmobile.SetSetupPanel("http://127.0.0.1:8770/nina/setup.html")
	// her own screen: her face and the conversation (acasa's ha-ui www/nina, put in the app's files as
	// nina-ui and served by her panel at /nina/), remote: her card alone, no Home Assistant beside it
	fmobile.SetPanel("http://127.0.0.1:8770/nina/shell.html?remote&fps=20,8&lite&scale=0.7")
}

// start is Nina in the app (2026-11-28): the same persona as at home (nina-live app: her rules, her voice,
// her tasks, her settings and guided setup, her screen's stage), from the app's files: nina/nina.yaml (the
// tablet's config: no Home Assistant), nina/dialogue.yaml, nina/nina.md, nina/voice.md, catalog/ (her rules'
// image, built with the APK). The tablet's own radio, alarms and timers are the deployment's tools.
func start(ctx context.Context, files string) (*dialogue.Dialogue, error) {
	os.Setenv("HOME", files) // the config's ~/ (Android's own HOME is not the app's)
	limitMemory()            // her Go memory, within the device's (memory.go)
	raw, err := os.ReadFile(filepath.Join(files, "nina", "nina.yaml"))
	if err != nil {
		return nil, fmt.Errorf("her config: %w", err)
	}
	if w, ok := place(filepath.Join(files, placeFile)); ok { // her place, from the app's own files: never in a committed config
		raw = append(raw, []byte("\nservices:\n  weather: "+w+"\n")...)
	}
	var c app.Config
	if err := app.LoadConfig(raw, &c); err != nil {
		return nil, fmt.Errorf("her config: %w", err)
	}
	b := app.Backends{Device: app.NoDevice{}, // no home devices until the home-assistant plugin is installed: an empty house (nina/home.map.json)
		Music:   androidMusic{},                   // the Android plugin: the app's media player is the music domain's backend
		Tools:   []tasks.Tool{intentsTool(files)}, // and its intents tool (opens things on the device)
		Restart: func() { fmobile.Act("app.restart", nil) },
		Has:     []string{"android", "android-actions/1"}} // for the plugins' needs: her app on a phone or tablet (its action set 1)
	// the home: the home-assistant plugin's when it is installed (its Settings: the address, e.g. http://192.168.1.140:8123,
	// and a token), discovered from its registries; else the empty house. Her own player stays hers
	if b, err = app.WithHome(ctx, c, b); err != nil {
		return nil, fmt.Errorf("the home: %w", err)
	}
	a, err := app.New(ctx, c, b)
	if err != nil {
		return nil, err
	}
	fmobile.SetupMode(a.SetupOnly) // no Gemini key yet: the app shows her setup's guide, not her face
	if err := a.Start(ctx); err != nil {
		return nil, err
	}
	fmobile.OnStopped(func(kind, what, why string) { // the app's radio stopped without her: her music rules are told
		if kind == "radio" {
			a.RadioStopped(what, why == "person")
		}
	})
	return a.D, nil
}

// placeFile is her place for the weather in the app's private files, typed on the start page as her keys are.
const placeFile = ".config/nina/place"

// place reads "lat, lon" (or "lat lon") from the file: the services.weather value, or false when it is missing or
// not two numbers in range.
func place(path string) (string, bool) {
	b, err := os.ReadFile(path)
	if err != nil {
		return "", false
	}
	f := strings.FieldsFunc(string(b), func(r rune) bool { return r == ',' || r == ' ' || r == '\n' || r == '\t' || r == ';' })
	if len(f) != 2 {
		return "", false
	}
	lat, err1 := strconv.ParseFloat(f[0], 64)
	lon, err2 := strconv.ParseFloat(f[1], 64)
	if err1 != nil || err2 != nil || lat < -90 || lat > 90 || lon < -180 || lon > 180 {
		return "", false
	}
	return fmt.Sprintf("{lat: %.4f, lon: %.4f}", lat, lon), true
}
