# Sealbook App

Sealbook App is the Android client for the Sealbook ecosystem. It gives you a secure, mobile-friendly way to manage your contacts, calendars and notes, switch between address books and notebooks, pair new devices, and keep your data synced with a running Sealbook server.

![Overview.png](Overview.png)

> [!IMPORTANT]
> This repository is a Sealbook **client**. To use Sealbook on an Android
> device you also need a server: [sealbook](https://github.com/silent-sphinx/sealbook).

> [!WARNING]
> Sealbook is in early development and is not ready to be your only copy of
> anything. Keep a backup of your data elsewhere.

This app is built with Jetpack Compose and is designed to work alongside the Sealbook backend.

## Installing Sealbook from Source

Before you build the app, make sure you have:

- Android Studio (latest stable version recommended)
- JDK 17
- Android SDK with API level 37 installed
- A running Sealbook server

### Getting started

#### 1. Clone the repository

```bash
git clone <your-repo-url>
cd sealbook-app
```

#### 2. Open in Android Studio

Open the project folder in Android Studio.

If Android Studio prompts you to sync Gradle, accept it and let the project download dependencies.

#### 3. Start a Sealbook backend

The Android app expects a running Sealbook server. If you are working in the full Sealbook project, start the backend from the main `sealbook` workspace before launching the app.

Typical flow:

```bash
cd ../sealbook
cargo run -p sealbook-server
```

Then, in the app, use the server settings button to point the app at your server URL.

#### 4. Build and run

Run every command below from the root of this repository.

##### Run on the emulator (debug build)

Use this while developing. Start the emulator from Android Studio's Device
Manager first, then build, install and launch the app:

```bash
./gradlew installDebug && adb -e shell am force-stop com.sealbook.app && adb -e shell monkey -p com.sealbook.app 1
```

Run the same command again after every code change. `adb -e` targets the
emulator, so a phone plugged in at the same time is left alone.

##### Build an APK for a phone (optimised build)

Use this to try the app on a physical phone as a release build would run:

```bash
./gradlew assembleStaging
```

The APK is written to `app/build/outputs/apk/staging/app-staging.apk`. Copy it
to the phone and open it to install, or install it over USB with
`adb -d install -r app/build/outputs/apk/staging/app-staging.apk`.

The `staging` build type is the release build (R8-optimised, no debug
certificate) signed with the local debug key, so it installs over a debug build
and keeps the app's data. Like a release build, it trusts only certificates the
phone already trusts, so point it at a server with a publicly trusted
certificate, not a development server.

##### Build a release APK for distribution

```bash
./gradlew assembleRelease
```

This writes an unsigned APK to `app/build/outputs/apk/release/`; sign it with
your release key before distributing it.

Publishing a GitHub release does the same from a clean build, signs the APK and
attaches it with its checksum. The tag must be `v` followed by `versionName`,
and the repository needs these Actions secrets:

| Secret | Value |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | The release keystore, base64 encoded |
| `ANDROID_KEYSTORE_PASSWORD` | Its password |
| `ANDROID_KEY_ALIAS` | The alias of the signing key in it |
| `ANDROID_KEY_PASSWORD` | That key's password |

Keep a copy of the keystore outside GitHub: Android only installs an update
signed with the same key as the app it replaces.

## Development

When using the Android Studio emulator with a Sealbook server running on the
development machine, forward the server port before launching the app:

```bash
adb -e reverse tcp:8443 tcp:8443
```

Then build and launch as in [Run on the emulator](#run-on-the-emulator-debug-build).

Set the app's server URL to `https://127.0.0.1:8443`. The reverse tunnel maps
the emulator's loopback address to the host server and may need to be recreated
after restarting the emulator.

### Trusting a development server

A Sealbook server generates its own self-signed certificate, which no public CA
vouches for. **Debug builds** therefore add one certificate to the trust anchors,
from `app/src/debug/res/raw/cert.pem`. Release builds do not: they trust the
system store and nothing else, because a certificate shipped as an app-wide trust
anchor means whoever holds its private key is trusted by every install.

Keep the two in step by having the server write its certificate straight into the
debug source set:

```bash
SEALBOOK_CERT_EXPORT=/path/to/sealbook-app/app/src/debug/res/raw/cert.pem \
  cargo run -p sealbook-server
```

Then rebuild the app. A stale copy shows up as:

```
SSLHandshakeException: java.security.cert.CertPathValidatorException:
Trust anchor for certification path not found.
```

That message means the certificate does not match, not that the handshake itself
is unsupported.

### Testing against a live server

`VaultInstrumentedTest` drives registration, writes, manifest verification,
recovery and a password change against a real server, on a real device. It is the
only check that covers the wire protocol and the TLS handshake, which the server
restricts to TLS 1.3 with `X25519MLKEM768`:

```bash
adb reverse tcp:8443 tcp:8443
./gradlew :app:connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.sealbookServer=https://localhost:8443
```

The data tests skip when no server is reachable, so an offline build still passes.
The handshake test does not: a device that cannot complete it cannot use Sealbook
at all, and that is worth failing over.

## Contributing

Contributions are welcome. If you want to improve the app, please keep changes focused, follow the existing Compose patterns, and test on emulator or real device before submitting your work.

## License

This project is part of the Sealbook ecosystem. Please check the repository root or project licensing details for the current usage terms.
