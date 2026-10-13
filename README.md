# Sealbook App

Sealbook App is the Android client for the Sealbook ecosystem. It gives you a secure, mobile-friendly way to manage your contacts, calendars and notes, switch between address books and notebooks, pair new devices, and keep your data synced with a running Sealbook server.

This app is built with Jetpack Compose and is designed to work alongside the Sealbook backend and other clients such as the web app and CLI.

## What this app does

- Create and sign in to a Sealbook account
- Unlock the app with your device password or your fingerprint
- Pair a new device or recover an existing account
- Manage contact records and address books
- Keep a relationship history on a contact: how you met, interests, food, music,
  pets, career, relationships, life events, family and friends
- Keep calendars and events, including repeating events
- Write notes in Markdown, organised into notebooks and nested into a tree
- Search and filter contacts, events and notes quickly
- Import and export contact data, `.ics` calendars, and notes as Markdown or JSON
- Export the whole account as one JSON file
- Choose which sections you use and what colour the app is, synced to every client
- Open the vault for reading when the server cannot be reached
- Configure server settings from inside the app
- Sign out, which ends the server session and forgets this device's keys
- Keep device secrets stored securely on the Android device

## Architecture

This project is a native Android app that connects to a Sealbook server using the app's networking and sync layers. The app stores encrypted local data and uses the Sealbook protocol to communicate with the backend.

The app is organized around:

- Jetpack Compose UI
- ViewModels for app state
- encrypted local storage for device credentials
- backend API + sync integration
- import/export utilities for contact and calendar data

Contacts, calendars and notes share one encrypted collection. A contact, an
address book, a calendar, an event, a note, a notebook and the account settings
are all ordinary objects in it, told apart only by their content type, and every
read and write of any of them goes through `VaultClient`, which attaches the
revision and the device-signed manifest the protocol requires and verifies a read
against that manifest before anything is decrypted. All three screens read the
vault through one call, `VaultClient.readAll`, so none of them can see a
different set of objects from the others.

### Keeping what this build does not own

An object's payload is shared with every other client, and this one is not always
the newest. Every write therefore merges onto the payload it was read from, so a
field written by a later client, or by the web client's relationship sections,
survives an edit here instead of being dropped. `Payload.kt` holds that rule and
the schema version it travels with.

### Account settings

Which sections the account uses, how much of a contact to show, and the accent
are one sealed object under a reserved id, not a device preference: they sync, so
an account set up here opens the same way in `sealbook-web`. A client that does
not know the content type ignores the object, which reads as everything being
switched on rather than as a broken sync.

### Offline

A successful read leaves an encrypted snapshot of the vault's plaintext on the
device, under a key in the Android keystore, beside the device secrets. When the
server cannot be reached at unlock, the vault opens from that snapshot for
reading only: a write has to be signed into a manifest the server hands back, so
there is nothing to queue, and the header says so rather than leaving the first
failed save to explain it.

## Notes

Notes are Markdown, stored as the protocol defines them, so a note written here
opens in `sealbook-web` and the CLI unchanged:

- A note belongs to a **notebook**, and may point at a **parent note**, which is
  what makes a notebook a tree. Nothing validates those pointers, so a note whose
  parent is missing, is itself, or sits on a cycle is drawn at the top level
  rather than being allowed to disappear.
- The editor has no save button: the note is written a moment after the typing
  stops and again on the way out.
- The body is parsed and drawn as composables, never as HTML, and a link is only
  a link if its scheme passed `Markdown.safeHref`.
- Tables carry what the pipe grammar cannot spell (row height, cell fill,
  rowspan) in a trailing `<!-- sealbook:table ... -->` comment, so every other
  reader renders the table and shows nothing extra.

## Calendars

Calendar data is stored as the protocol defines it, so an event made here opens
in `sealbook-web` and the CLI unchanged:

- A **timed** event stores a UTC instant plus the IANA zone it was composed in,
  so it keeps its wall-clock time across a daylight-saving change and when the
  device moves.
- An **all-day** event stores plain local dates, and its end date is
  *inclusive*.
- A **repeat rule** is stored as a narrow, explicit rule rather than an RFC 5545
  `RRULE` string: daily, weekly, monthly (by date or by nth weekday) and yearly,
  with an interval, and an `until` or a `count`. Importing an `.ics` rule that
  cannot be expressed this way drops the rule rather than approximating it, so a
  series never lands on days the file did not name.

`CalendarWireParityTest` pins this client's payload against the literal bytes
`sealbook-web` writes, because a round-trip test of either client on its own
cannot catch a field the two disagree about.

## Requirements

Before you build the app, make sure you have:

- Android Studio (latest stable version recommended)
- JDK 17
- Android SDK with API level 37 installed
- A running Sealbook server

## Getting started

### 1. Clone the repository

```bash
git clone <your-repo-url>
cd sealbook-app
```

### 2. Open in Android Studio

Open the project folder in Android Studio.

If Android Studio prompts you to sync Gradle, accept it and let the project download dependencies.

### 3. Start a Sealbook backend

The Android app expects a running Sealbook server. If you are working in the full Sealbook project, start the backend from the main `sealbook` workspace before launching the app.

Typical flow:

```bash
cd ../sealbook
cargo run -p sealbook-server
```

Then, in the app, use the server settings button to point the app at your server URL.

### 4. Build and run

You can run the app from Android Studio using the device emulator or a physical Android device.

To build from the command line:

```bash
./gradlew assembleDebug
```

To install the debug build on a connected device or emulator:

```bash
./gradlew installDebug
```

## Development

When using the Android Studio emulator with a Sealbook server running on the
development machine, forward the server port before launching the app:

```bash
adb reverse tcp:8443 tcp:8443
```

Build, install, and launch the updated app with:

```bash
./gradlew installDebug && adb shell am force-stop com.sealbook.app && adb shell monkey -p com.sealbook.app 1
```

Set the app's server URL to `https://127.0.0.1:8443`. The reverse tunnel maps
the emulator's loopback address to the host server and may need to be recreated
after restarting the emulator. Physical devices should use the development
machine's LAN address instead.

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

## Important notes

- The app is designed to work with a running Sealbook server; it is not a standalone app, though it opens for reading from its offline snapshot once a read has succeeded at least once.
- Events belong to a calendar, so the calendar screen asks you to create one before you can add an event.
- The default address book, notebook and calendar sit under reserved ids, so the one another client created is the one this app uses. The default notebook cannot be deleted.
- Your server URL can be changed in the app from the settings gear in the login screen.
- Device enrollment and recovery flows are included for account pairing and restore scenarios.
- Local device secrets are kept in Android secure storage.

## Troubleshooting

### Gradle sync issues

- Make sure JDK 17 is selected in Android Studio
- Check that the Android SDK is installed and configured
- Run a Gradle sync from Android Studio

### App cannot connect to server

- Confirm that your Sealbook server is running
- Verify the server URL is correct
- Check that the server is reachable from the device or emulator
- Make sure the certificate and networking settings match your environment

### Build errors on a fresh machine

- Install missing Android SDK packages
- Accept the Android licenses
- Sync project with Gradle files

## Contributing

Contributions are welcome. If you want to improve the app, please keep changes focused, follow the existing Compose patterns, and test on emulator or real device before submitting your work.

## License

This project is part of the Sealbook ecosystem. Please check the repository root or project licensing details for the current usage terms.
