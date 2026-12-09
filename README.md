# Nina Pocket

Nina ([nina-live](https://github.com/nina-ai-dev/nina-live)) as an Android app: her voice (fsttm-live's
dialogue on Gemini Live), her rules and tasks (pi) running on the device, her own screen (her face and the
conversation) in a WebView, and the device's own actions (the radio in the app's player, alarms and timers
through the Clock app). No wake word: she listens while she is in front.

| variant | CPU | Android | for |
|---|---|---|---|
| `arm32` | armeabi-v7a | 7.1+ (minSdk 25, target 25) | the Fire 7 (2017) on LineageOS 14.1 |
| `arm64` | arm64-v8a | 8+ (minSdk 26, target 34) | newer phones |
| `arm64-open` | arm64-v8a | 8+ (minSdk 26, target 34) | newer phones, without Google Play services (the open catalogues): the pairing QR read by the phone's own scanner app, no Google sign-in |

The app knows no persona: fsttm-live's `pkg/mobile` is the bridge (the mic in, her voice out, the device's
actions, the start page with her keys), nina-live's `mobile/` (Nina's package in the app, its own Go module there; this repo's `nina/` is only the bind module
that requires it) registers Nina into it. Her files (the
catalog with its built image, her character, her config, her face from nina-kiosk) are inside the APK and copied
into the app's private files on the first start and after an update. Her Gemini key and, optionally, her
place for the weather are typed on the start page and stay on the device.

## Install and update

Releases are on [GitHub Releases](https://github.com/nina-ai-dev/nina-pocket/releases), both variants signed with
the release key (certificate SHA-256 `08:E8:F0:80:82:08:E8:90:2C:F4:D1:44:DF:01:C0:43:C7:7F:55:B8:91:ED:76:3C:D5:2B:96:36:44:CD:2F:A2`).
The package `live.nina.pocket` is registered for Android developer verification under a limited-distribution
account: a certified phone must be one of its authorized devices (ask the maintainer to add yours).

Updates: [Obtainium](https://github.com/ImranR98/Obtainium) follows the releases. On the phone, open
[`obtainium://add/https://github.com/nina-ai-dev/nina-pocket`](obtainium://add/https://github.com/nina-ai-dev/nina-pocket),
then in Add app set *Filter links by regex* to `nina-pocket-arm64\.apk` (or `nina-pocket-arm64-open\.apk`, `nina-pocket-arm32\.apk`), *Expected signing certificate hashes* to
the SHA-256 above, and Add. Obtainium then offers each new release and refuses an APK signed with another key.
Obtainium's own authors have said they will not register for developer verification, so it may stop
installing on certified devices once Google enforces it (2027 outside the first countries).

## Build

Gradle (the wrapper in `gradle/`, the Android Gradle plugin 8.13, JDK 17+: Android Studio's `jbr` is used when
`JAVA_HOME` is not set), the NDK and gomobile.

    ./build.sh arm32            # or arm64; --install puts it on the adb device
    # → out/nina-pocket-<variant>.apk

`build.sh` runs `./gradlew assemble<Variant>Release`; Gradle's `ninaPrepare<Variant>` task first runs
`build.sh <variant> --prepare`, which binds the Go side with gomobile (fsttm-live's `pkg/mobile` and nina-live's
`mobile/`, from the bind module `nina/`) and gathers her files (catalog, image, prompts, face, plugins, the ONNX runtime and models) into
`out/<variant>/`; Gradle compiles the Java, packs, signs and copies the APK to `out/`. Android Studio opens this
directory as the project (`./gradlew assembleArm64Release -Pnina.prepare=false` reuses what was prepared).
`./build.sh <variant> --legacy` is the old build without Gradle (aapt2, javac, d8, zipalign, apksigner), kept until
the Gradle build is proven; it has no Google Play services sign-in.

The arm64 flavor signs in to Google through Google Play services when the phone has them (`src-play/`,
play-services-auth's AuthorizationClient: Android's own account sheet and Nina's Android OAuth client, matched by
the package and the release key's certificate); without them (the Fire, arm32) her setup signs in in the browser.

The repos beside this one: `fsttm-live`, `nina-live`, `nina-kiosk`, `perotheia-packages/metis-lang` (REPO_ROOT).
CI (`.github/workflows/build.yml`) builds both variants from them; refs are inputs of a manual run.
Signing: `scripts/make-signing-key.sh` (once, by the owner) makes the release key in `~/.config/nina/` and
sets the CI secrets `KEYSTORE_B64`, `KEYSTORE_PASS`, `KEY_ALIAS`; Gradle signs with `KEYSTORE`/`KEYSTORE_PASS`/
`KEY_ALIAS` from the environment, else with `~/.config/nina/nina-pocket-release.jks` and its `.pass` when they are
there, else with the SDK's debug key; without the secrets a branch build in CI signs with a throwaway key. A
release: push a tag `v*` (e.g. `git tag v0.1.0 && git push --tags`): both APKs are built, signed with the release
key, and attached to a GitHub release.
## Measured (Fire 7 2017 "austin", LineageOS 14.1, MT8127, armeabi-v7a, 1 GB; 2026-11-27)

Nina's dialogue running (Gemini Live, pi on Gemini Flash), turns spoken from Pascal's speakers (Paradee):

| What | Value |
|---|---|
| Cold start to the activity displayed | 976 ms (`am start -W`) |
| First audio after a turn | 569, 583, 588, 614, 990 ms (5 turns) |
| Memory | 75 MB PSS in all (Dalvik 2.5 MB; Go heap 3–17 MB), 114 MB RSS |
| CPU, the app | median 8 %, max 26 % of one core while she speaks (2 cores online) |
| CPU, audioserver | median 17 % (the voice-communication capture: the platform's echo canceller) |
| WebView frames | 101 frames, 27 % janky, 50th 11 ms, 90th 26 ms, 99th 40 ms (the panel's bubble updated per word) |
| Thermal zone 0 | 39 °C |

The jank is the conversation bubble re-rendered on every streamed word; batching those updates (one
render per animation frame) is the first thing to try if the panel feels slow.

### Her face (nina-kiosk's nina-card, `shell.html?remote`), same day

At rest, the app's CPU and the WebView's frame time, by setting:

| Setting | CPU at rest | Frame 50th |
|---|---|---|
| parallax shader 30/15 fps, blur over her face (the card's defaults) | 29–40 % | 31 ms |
| CSS sway instead of the shader (`parallax=0`) | 37–59 % | 48 ms |
| shader 20/8 fps (`fps=20,8`) | 19–32 % | 32 ms |
| + no blur (`lite`) | 17–25 % | 15 ms |
| + 0.7 resolution (`scale=0.7`): **Nina's setting** | 14–22 % | 15 ms |

During a reply at Nina's setting: 41–55 % CPU, 7 % janky frames, 50th 12 ms (the plain panel before the
batching: 27 % janky). The blur (`backdrop-filter`) was half of every frame: each new frame of her face
re-blurs what lies under the bubbles.

## Third-party code

The arm64 build ships Microsoft's ONNX Runtime (`libonnxruntime.so` from `onnxruntime-android` 1.32.0, MIT) for the
wake word; its notice is `third_party/onnxruntime-LICENSE.txt`, packed into the APK as `assets/licenses/`.
It also runs the noise filter there (her settings: "Noise filter", on by default): Silero VAD v4
(`silero_vad.onnx` from sherpa-onnx's release, sha256 pinned in build.sh, MIT, `third_party/silero-vad-LICENSE.txt`)
confirms an utterance is a voice before it starts. The 32-bit build has no ONNX runtime: neither the wake word nor
the noise filter is offered there.
