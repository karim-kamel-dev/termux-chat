# termux-chat

An Android front end for Termux that turns the terminal into a chat. You type a command, it runs
in Termux, and the output comes back as messages you can read and scroll instead of a wall of
terminal text.

**Status: in development, incomplete.** The app builds and runs, but it is unfinished and not
released. Expect missing pieces and rough edges.

## What it can do

- Chat-style shell: each command and its output is a message in a conversation.
- Buttons for the commands used most, so common work does not need typing on a phone keyboard.
- A task list you can add to and run from the app.
- A library of saved snippets and notes.
- An optional local AI helper. It only ever talks to a model server on `127.0.0.1` (a
  `llama-server` running inside Termux): no cloud service, no API key, no key stored in the app.
- An entry point for the Linux desktop inside Termux (X11).
- A crash log kept on the device.

## What it cannot do

- Nothing works without Termux. The app drives Termux through `RUN_COMMAND`, so Termux has to be
  installed from F-Droid and `allow-external-apps=true` set in `~/.termux/termux.properties`.
- No root. Commands run with Termux's own user, so system-level tasks fail the way they would in a
  normal Termux session.
- The AI tab does nothing unless you start a local model server yourself; there is no hosted
  fallback.
- Not on Google Play, no accounts, no sync. Everything stays on the phone.
- No automated tests of the UI; the only instrumented test is the generated example.

## How to run

`.github/workflows/build-apk.yml` builds a debug APK in GitHub Actions and attaches it to a
pre-release. Locally, with the Android SDK 34 and JDK 17:

```
./gradlew assembleDebug
```

Install `app/build/outputs/apk/debug/app-debug.apk`, then open Termux once and run:

```
mkdir -p ~/.termux
echo "allow-external-apps=true" >> ~/.termux/termux.properties
termux-reload-settings
```

## Licence

MIT, see [LICENSE](LICENSE).
