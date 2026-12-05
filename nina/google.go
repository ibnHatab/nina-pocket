package nina

import (
	fmobile "github.com/nina-ai-dev/fsttm-live/pkg/mobile"

	"github.com/ibnHatab/nina-pocket/nina/playauth"
)

// Google's sign-in through Google Play services (PROTOTYPE; nina/playauth): the app's actions ask, and the app answers
// here. TODO(nina-google-plugin): her Google setup asks playauth for the token when playauth.Available(), and keeps
// its browser sign-in otherwise.
func init() { playauth.Act = fmobile.Act }

// GoogleAuthorized is the app's answer to the authorization id (PlayAuth.java: Nina.googleAuthorized): the token
// and its scopes, or why not, as JSON. It returns at once.
func GoogleAuthorized(id, result string) { playauth.Deliver(id, result) }
