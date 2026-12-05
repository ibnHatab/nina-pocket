// Package bind is nina-pocket's bind module: what gomobile binds into the app (build.sh): fsttm-live's bridge
// (pkg/mobile) and Nina's package, nina-live's mobile/ (her persona in the app: one package, not a copy here). The
// imports keep them required.
package bind

import (
	_ "github.com/nina-ai-dev/fsttm-live/pkg/mobile"
	_ "github.com/nina-ai-dev/nina-live/mobile"
)
