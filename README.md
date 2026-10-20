# CEC Bridge

![CEC Bridge icon and Google TV banner](design/icon-preview-A.png)

An Android TV app that sends the TV remote's **CH+ / CH− and number keys** to the device on an HDMI
input over **HDMI-CEC**, instead of letting the TV hand them to its own channel app.

Built for a **TCL 55C6K (Android TV 12, Google TV)** with a **Yettel TV Box** on HDMI 2. On that TV,
pressing CH+ on an HDMI input switches to the next input, and the number keys open TCL's own channel
overlay: TCL's TV app forwards only a fixed list of keys over CEC, and channel and number keys aren't
on it. See [docs/how-it-works.md](docs/how-it-works.md) for the details.

## Features

- **Per-input forwarding:** turn forwarding on for any HDMI input; the input list shows the CEC
  device on each port (e.g. *HDMI 2 · Yettel TV Box*).
- **From other screens and apps:** optionally pick one input to jump to when CH or a number is pressed
  anywhere else; the TV switches there (which also wakes the device) and then sends the key.
- **Extra keys** (off by default): Guide, Info, Last channel, Subtitles, Audio track. These are sent
  only while an enabled input is showing and never switch inputs.
- **Master switch** to pause everything, and **notices** ("Switching to…", optional "CH+ → device"),
  each toggleable.
- Number keys still type normally in search boxes and PIN fields.
- Starts by itself after boot; nothing needs to run on a PC.
- One UI-style settings screen made for the TV remote.

## How it works

```
remote key ──► KeyCatcherService (accessibility, catches CH/digits before TCL's app)
                 │  loopback socket, per-install secret
                 ▼
               CecDaemon (runs as the shell user, which holds android.permission.HDMI_CEC)
                 │  IHdmiControlService.sendKeyEvent (binder transaction 16)
                 ▼
               HDMI-CEC <User Control Pressed> ──► Yettel TV Box
```

Ordinary apps can't send CEC commands, but the shell user can. The app starts its helper through the
TV's own ADB-over-network port (`127.0.0.1:5555`) with a tiny built-in ADB client (`AdbShell`). It
does this at boot and whenever the helper is gone. If the helper isn't running, keys pass through
untouched, so the worst case is the TV's stock behavior.

| File | Role |
|---|---|
| `KeyCatcherService` | Accessibility service: decides per key whether to forward, tracks the active input |
| `DaemonLink` | Socket to the helper; starts/replaces it over local ADB; input list and routing |
| `CecDaemon` | Shell-side helper: sends keys over CEC, switches inputs, lists HDMI ports |
| `AdbShell` | Minimal ADB client (RSA auth, `shell:` service) |
| `MainActivity`, `Ui` | Settings screen |
| `Config` | TV-specific values: HDMI 2 defaults, ports, TCL package names |

## Setting up the TV

1. **Developer options:** Settings › System › About › tap *Android TV OS build* 7 times.
2. **Network debugging:** Settings › System › Developer options › turn on **Network debugging**
   (USB debugging too, if offered). Leave it on; the app needs it to start its helper.
3. **Install:** download `cec-bridge.apk` from the [latest release](../../releases/latest), then from
   a PC on the same network:
   ```
   adb connect <tv-ip>:5555
   adb install -r cec-bridge.apk
   ```
4. **Allow auto-start:** TCL blocks third-party apps from starting by themselves. Allow it once:
   ```
   adb shell appops set net.cecbridge APP_AUTO_START allow
   ```
   The helper restores this by itself afterwards if a firmware update resets it.
5. **Accessibility:** open CEC Bridge › *Accessibility service*, and turn on **CEC Bridge key
   forwarding**.
6. **Approve debugging:** the TV asks *"Allow USB debugging?"* for **CEC-Bridge@tv**. Tick **Always
   allow** and press **Allow**.
7. In the app, check that both status chips are green, then pick your inputs.

## Building

Needs Windows, PowerShell, a JDK (17+), and the Android tools, which `get-sdk.ps1` downloads from Google
into `sdk/` (git-ignored):

```
./scripts/get-sdk.ps1
./build.ps1
```

This produces `cec-bridge.apk`, signed with **`cec-bridge.keystore`** (password `cecbridge`). Keep
the keystore: Android only installs an update over the existing app if it's signed with the same key.
Without it you'd have to uninstall first, which loses the settings and the debugging approval. The
signing certificate's SHA-256 is `0f607d89bfc928b9ee97f41a3cc5b2845685bac310989b8d949f5f32a866a227`.

No Gradle: `build.ps1` runs aapt2 → javac → d8 → zipalign → apksigner directly. Bump `--version-code`
and `--version-name` in `build.ps1` (and the version label in `MainActivity`) for each release.

The icon is a vector (`res/drawable/ic_launcher_*.xml`); `design/RenderIcon.java` draws the same shapes
for the banner PNG and the preview:

```
java design/RenderIcon.java res design/icon-preview-A.png A
```

## After a TCL firmware update

```
./scripts/check-tv.ps1 -Tv <tv-ip>
```

This is read-only. It checks that ADB, the app, the accessibility service, the helper and auto-start
are all in place, that the HDMI service's `sendKeyEvent` call number is still 16, and whether TCL's TV
app changed. If the TV app changed, TCL may have changed which keys it forwards; repeat the analysis
in [docs/how-it-works.md](docs/how-it-works.md).

## Troubleshooting

| Symptom | Fix |
|---|---|
| App says *Network debugging is off* | Turn on Developer options › Network debugging |
| *Waiting for approval* | Accept the *Allow debugging?* prompt on the TV with **Always allow** |
| Keys do TCL things again after a reboot | Check auto-start: `adb shell appops get net.cecbridge APP_AUTO_START` should say `allow` |
| *Key forwarding: OFF* | Accessibility settings › turn on CEC Bridge key forwarding |
| Box doesn't react to a key | Not every box supports every CEC key; try another extra key, or use the box remote |
| Box moved to another HDMI port | Enable that input in the app; the old default (HDMI 2) is only used before the first input scan |

To uninstall: `adb uninstall net.cecbridge` (or Settings › Apps). The helper stops with the next
reboot, or right away with
`adb shell pkill -f '^app_process /system/bin net[.]cecbridge[.]CecDaemon'`.

## Security notes

- The helper only listens on `127.0.0.1` and refuses any connection without the app's per-install
  secret. The secret travels in the helper's environment, which other apps can't read (`/proc` is
  mounted with `hidepid=2`).
- The app holds an approved ADB key, so it has shell-level access on the TV. That's what makes CEC
  possible, and it's why the keystore and the TV's debugging approvals deserve care.
- With Network debugging on, other devices on your network can *ask* to connect, but each one has to be
  approved on the TV screen.
