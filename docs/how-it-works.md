# How it works: findings on the TCL 55C6K

Notes from reverse-engineering the TV (firmware `TCL/G08_4K_GB/G08:12/STT2.221228.001/AS35`,
security patch 2025-04-05), so they don't have to be rediscovered. Everything here came from logs,
`dumpsys`, and disassembling the TV's own jars with `dexdump`. Nothing on the TV was modified to find it.

## Why the keys don't reach the box

- On an HDMI input, keys go to TCL's TV app **`com.tcl.tv`** (`/system_ext/app/TIF_LiveTV`, version
  `3.12.03_d0cae4a_250707`, running as the system user). `TVActivity.dispatchKeyEvent` hands each key to
  `ThirdModuleKeyDispatcher`, which tries, in order: AirPlay → HbbTV → MHL → **CEC** → MHEG → teletext
  → Ginga.
- The CEC step (`dispatchCECKeyEvent`) forwards a key only if T-Link (CEC) is on, the input is a
  passthrough (HDMI) input, a CEC device is connected, **and** `MidWareKeyMap.isCECSupportKey(key)` is
  true. That list is **hard-coded** (packed-switch tables in the code, no setting, property or config
  file behind it):

  | Method | Keycodes accepted |
  |---|---|
  | `isCECSupportKey` | 86–90 (media), 126/127 (play/pause), 4070, 4072–4075, *or everything if `isNewSettingApk()`* |
  | `tifCecKeyFilter` (new settings app) | 4 (Back), 19–23 (D-pad/OK), 66, 86–90, 126/127, 183–186 (colors), 4070, 4072–4075, 4095 |
  | `tifCecKeyMap` (old settings app) | 4, 9, 11–16, 19–25, 66, 86–90, 126/127, 164, 183–185, 4070, 4072–4075 |

  CH+ (166), CH− (167) and the digits 0–9 (7–16) never make it through the active path. Instead, CH±
  on an HDMI input makes the TV **switch to the next input** (seen as a CEC `<Set Stream Path>` to the
  next port), and digits open TCL's channel overlay.
- The hidden factory menu (`com.tcl.factory.view`) has no CEC key options, only a hotel-mode
  CEC power setting.

## Why the app can't simply be patched

- `TIF_LiveTV.apk` lives on the read-only system partition and is signed with TCL's platform key, so
  it can't be replaced or updated with a modified copy.
- A re-signed copy would run as a normal app, without the system user's rights to show HDMI inputs
  or send CEC.
- Root isn't realistic: locked bootloader (`ro.boot.vbmeta.device_state=locked`), verified boot
  `green`, `user` build, 2025-04 security patch.

## How CEC Bridge sends keys anyway

- The **shell user holds `android.permission.HDMI_CEC`** on this TV (`dumpsys package com.android.shell`).
- The HDMI service is registered as `hdmi_control` with TCL's wrapper interface
  `android.hardware.hdmi.ITclHdmiControlServiceEx`. That's why `service call hdmi_control 16 ...` fails
  ("Binder invocation to an incorrect interface"): `service call` writes the wrapper's descriptor, but
  standard calls are delegated to `IHdmiControlService.Stub`, which checks for
  `android.hardware.hdmi.IHdmiControlService`. Writing that token from Java (`Parcel.writeInterfaceToken`)
  works.
- `IHdmiControlService.Stub.TRANSACTION_sendKeyEvent = 16` (read from the TV's `framework.jar`;
  `tools/dexconst.py` extracts it). Arguments: `int deviceType (0 = TV), int androidKeyCode,
  boolean isPressed`. The framework translates the Android keycode to a CEC UI command and sends
  `<User Control Pressed>`/`<Released>` to the active source.
- The framework's key table (`HdmiCecKeycode`) maps, among others: CH+ → 0x30, CH− → 0x31, digits →
  0x20–0x29, Guide → 0x53, Info → 0x35, Last channel → 0x32, Captions → 0x51, Audio track → 0x33,
  colors → 0x71–0x74. Power/Wakeup/Sleep are not in it. TCL additionally lists keycodes 3, 26 and 178 as
  unavailable for CEC.
- Running Java as the shell user: `CLASSPATH=<apk> app_process /system/bin net.cecbridge.CecDaemon`.

## Inputs and routing

- `dumpsys hdmi_control` lists the ports (`port_id 1..4` → CEC addresses `0x1000..0x4000`), the
  connected CEC devices (PlayStation 5 on port 1, Yettel TV Box on port 2, logical address 0x08), and
  `mActiveRoutingPath`, the active input. Reading it takes about 30 ms.
- `dumpsys tv_input` maps hardware inputs to ports: `com.tcl.tvinput/.TvPassThroughService/HW15..HW18`
  = HDMI 1..4. Switching inputs:
  `am start -a android.intent.action.VIEW -d content://android.media.tv/passthrough/<input id, / as %2F>`.
  Switching to an input wakes the CEC device on it.

## TCL's background-start blocker ("TclAppBoot")

- `ActiveServices` calls `ITclActiveServicesEx.canRestartServiceGo` (implemented in
  `/apex/com.tcl.tcore/javalib/tcl-service.jar`) and logs `[TclAppBoot]:forbid restart service ...`
  when it says no. That's how the accessibility service got blocked after a crash.
- The decision uses a per-app op **`APP_AUTO_START`** (`ignore` by default for third-party apps) plus
  master switches `app_auto_boot_auto_management=1` and `app_assoc_boot_auto_management=1` in
  `Settings.System`. `appops set net.cecbridge APP_AUTO_START allow` fixes it for this app only, and
  survives reboots.

## Gotchas met along the way

- `InputStream.readAllBytes()` is API 33; the TV is API 31.
- A helper started over a short ADB `shell:` session can die when the session closes: use
  `nohup setsid ... & sleep 1`.
- `pkill -f <class name>` also matches the shell running the command; anchor it:
  `pkill -f '^app_process /system/bin net[.]cecbridge[.]CecDaemon'`.
- build-tools 34's d8 crashes on enums compiled by JDK 21; `ExtraKey` is a plain class for that reason.
- This TV has no `nc`.
