# 96 — Android App Data Injection & Root SAF Grant Mechanics

> Empirical technical reference captured on a physical AYN Thor (Android 13 /
> API 33, SELinux Permissive, `PServerBinder` root) in December 2026 during the
> Phase 1 prototypes for [10-emulator-autoconfig.md](10-emulator-autoconfig.md).
> Companion to [97-ayn-root-research.md](97-ayn-root-research.md).

This document records the exact Android framework internals, filesystem
ownership rules, first-launch migration sentinels, hardware `InputDevice`
captures, and verified config formats needed to pre-configure freshly installed
Android apps from a rooted installer without launching their UI or rebooting.

---

## 1. Persisted SAF Tree URI Grants Without UI or Reboot

### Why naive approaches fail on Android 13+

Modern Android emulators store Storage Access Framework (SAF) tree URIs such as:

```text
content://com.android.externalstorage.documents/tree/primary%3AROMs%2Fn3ds
content://com.android.externalstorage.documents/tree/6664-3431%3AEmulation%2Froms%2F3ds
```

Writing that URI into an emulator's `SharedPreferences` or `.ini` file fails at
runtime with `SecurityException: Permission Denial` unless `UriGrantsManagerService`
holds a live **persistable prefix** grant for the target package's UID.

Direct inspection of Android 13's `/system/framework/services.jar`
(`com.android.server.uri.UriGrantsManagerService`,
`com.android.server.am.ActivityManagerService`, and
`com.android.server.am.ActiveServices`) plus live testing via `app_process`
confirmed **five framework constraints** that break naive root implementations:

1. **`IUriGrantsManager.grantUriPermissionFromOwner` rejects external callers.**
   In `UriGrantsManagerService.grantUriPermissionFromOwnerUnlocked`:
   ```java
   UriPermissionOwner owner = UriPermissionOwner.fromExternalToken(token);
   if (owner == null) throw new IllegalArgumentException("Unknown owner: " + token);
   if (fromUid != Binder.getCallingUid() && Binder.getCallingUid() != Process.myUid()) {
       throw new SecurityException("nice try");
   }
   ```
   - `newUriPermissionOwner(String)` was removed from public/hidden Binder
     interfaces in Android 10+ and lives exclusively on in-process
     `UriGrantsManagerInternal` inside `system_server`.
   - `Process.myUid()` inside `system_server` is `1000` (`SYSTEM_UID`), **not**
     `0` (`ROOT_UID`). A bare root `app_process` calling with
     `fromUid = externalStorageUid` hits `SecurityException("nice try")` even if
     it somehow held a valid owner token.

2. **`checkGrantUriPermissionUnlocked` explicitly blocks `uid=0` and `uid=1000`.**
   ```java
   int appId = UserHandle.getAppId(callingUid);
   if (appId == 1000 || appId == 0) {
       if (!"com.android.settings.files".equals(authority)
           && !"com.android.settings.module_licenses".equals(authority)) {
           Slog.w(TAG, "For security reasons, the system cannot issue a Uri "
               + "permission grant to " + grantUri
               + "; use startActivityAsCaller() instead");
           return -1;
       }
   }
   ```
   Even as `uid=0`, calling `am start-service`, `am start`, or `am broadcast`
   with `FLAG_GRANT_*` silently returns `-1` and issues no grant for
   `com.android.externalstorage.documents`.

3. **Only three external Binder entry points invoke `grantUriPermissionUncheckedFromIntent`.**
   Disassembling all of Android 13 `services.jar` (`classes.dex` + `classes2.dex`)
   shows the complete set of external callers:
   - `ActiveServices.startServiceInnerLocked` → `sendServiceArgsLocked` (`startService`)
   - `ActivityStarter.startActivityInner` (`startActivity`)
   - `ActivityManagerService.grantUriPermission(IApplicationThread, ...)` (`Context.grantUriPermission`)
   (Broadcasts do **not** grant persistable URI permissions.)

4. **Dropping UID to `com.android.externalstorage` hits package-visibility and BAL walls.**
   - `com.android.externalstorage` (`uid=10035` on Thor) does **not** hold
     `QUERY_ALL_PACKAGES` and cannot resolve arbitrary third-party services
     (`Unable to start service ... U=0: not found`).
   - Calling `IActivityTaskManager.startActivity` as `com.android.externalstorage`
     is aborted by Background Activity Launch (BAL) enforcement
     (`Abort background activity starts from 10035`).
   - Moreover, many target emulators declare **zero `<service>` components**
     (verified on Thor: `info.cemu.cemu`, `com.retroarch.aarch64`, and
     `org.ppsspp.ppsspp` all have `services.length == 0`), and launching an
     emulator's `Activity` flashes its UI and triggers first-run initialization
     before config seeding finishes.

5. **`ActivityManagerService.grantUriPermission` requires a live `ProcessRecord` + `QUERY_ALL_PACKAGES`.**
   ```java
   ProcessRecord r = getRecordForAppLOSP(caller); // throws SecurityException if caller == null
   if (mPackageManagerInt.filterAppAccess(targetPkg, r.uid, userId)) {
       return; // silently no-ops if caller lacks package visibility!
   }
   NeededUriGrants needed = mUgmInternal.checkGrantUriPermissionFromIntent(intent, r.uid, targetPkg, userId);
   mUgmInternal.grantUriPermissionUncheckedFromIntent(needed, null); // global grant (owner == null)
   ```
   A bare `app_process` has no `IApplicationThread` / `ProcessRecord`, so calling
   `IActivityManager.grantUriPermission(null, ...)` always throws
   `SecurityException: Unable to find app for caller null`.

### What *does* work: the verified 3-stage `documentsui` → `SafRelayService` relay

Two properties of `UriGrantsManagerService` unlock a clean, universal,
zero-UI-flash grant path:

- **`com.android.documentsui`** (`uid=10030` on Thor; `com.google.android.documentsui`
  on GMS builds) holds `android.permission.MANAGE_DOCUMENTS` **and** sees third-party
  exported services (`startService` resolves and delivers cleanly).
- **`UriGrantsManagerService.checkUriPermissionLocked`** permits any app that
  holds a grant of strength `>= STRENGTH_PERSISTABLE (3)` to re-grant
  `FLAG_GRANT_READ | WRITE | PERSISTABLE | PREFIX` to another package via normal
  `Context.grantUriPermission(...)`:
  ```java
  final int minStrength = ((modeFlags & FLAG_GRANT_PERSISTABLE_URI_PERMISSION) != 0)
      ? UriPermission.STRENGTH_PERSISTABLE   // 3
      : UriPermission.STRENGTH_OWNED;        // 1
  if (perm != null && perm.getStrength(modeFlags) >= minStrength) {
      return true;
  }
  ```
- **`IUriGrantsManager.takePersistableUriPermission(uri, modeFlags, toPackage, userId)`**
  accepts `uid=0` (`ROOT_UID`) with an explicit `toPackage` argument because
  `uid=0` satisfies `FORCE_PERSISTABLE_URI_PERMISSIONS`.

#### End-to-end 3-stage flow

```text
┌──────────────────────────────────────────────────────────────────────────────┐
│ Stage 1: SafGrantTool "relay" (app_process, starts uid=0)                    │
│   1. Resolve package holding MANAGE_DOCUMENTS                                │
│      (com.android.documentsui or com.google.android.documentsui)             │
│   2. Ensure tShop can receive startService (already foreground during        │
│      install, or `cmd deviceidle tempwhitelist -d 30000 <tshopPkg>`)         │
│   3. Os.setgid(docsUid); Os.setuid(docsUid);                                 │
│   4. IActivityManager.startService(                                          │
│        caller = null,                                                        │
│        intent = Intent(cmp = tShop/.autoconfig.SafRelayService,              │
│                        data = treeUri,                                       │
│                        extra("target_pkg") = targetPkg,                      │
│                        flags = READ | WRITE | PERSISTABLE | PREFIX (0xc3)),  │
│        resolvedType = null, requireForeground = false,                       │
│        callingPackage = docsPkg, callingFeatureId = null, userId = 0)        │
└────────────────────────────────────┬─────────────────────────────────────────┘
                                     ▼
┌──────────────────────────────────────────────────────────────────────────────┐
│ Stage 2: SafRelayService.onStartCommand (inside tShop's real app process)    │
│   • tShop has a real IApplicationThread + QUERY_ALL_PACKAGES                 │
│   • tShop now holds STRENGTH_PERSISTABLE prefix grant on treeUri             │
│   • Calls:                                                                   │
│       grantUriPermission(targetPkg, treeUri,                                 │
│           FLAG_GRANT_READ_URI_PERMISSION                                     │
│         | FLAG_GRANT_WRITE_URI_PERMISSION                                    │
│         | FLAG_GRANT_PERSISTABLE_URI_PERMISSION                              │
│         | FLAG_GRANT_PREFIX_URI_PERMISSION)                                  │
│   • Calls stopSelf(startId) — releases tShop's own temporary owned grant     │
│     immediately (verified: zero leftover grants on relay package afterward)  │
└────────────────────────────────────┬─────────────────────────────────────────┘
                                     ▼
┌──────────────────────────────────────────────────────────────────────────────┐
│ Stage 3: SafGrantTool "take" (app_process, uid=0)                            │
│   • Calls IUriGrantsManager.takePersistableUriPermission(                    │
│       treeUri, READ | WRITE (0x03), targetPkg, 0)                            │
│   • Result in UriGrantsManagerService (live immediately):                    │
│       mode=0x3 owned=0x0 global=0x3 persistable=0x3 persisted=0x3 [prefix]   │
│   • System flushes /data/system/urigrants.xml (ABX format) asynchronously    │
│     after ~10 s debounce                                                     │
└──────────────────────────────────────────────────────────────────────────────┘
```

#### Verified `dumpsys activity permissions` output (AYN Thor, Android 13)

```text
  * UID 10150 holds:
    UriPermission{f87051 content://com.android.externalstorage.documents/tree/primary%3Atshop_proto_3ds [user 0] [prefix]}
      targetUserId=0 sourcePkg=com.android.externalstorage targetPkg=org.azahar_emu.azahar
      mode=0x3 owned=0x0 global=0x3 persistable=0x3 persisted=0x3 persistedCreate=1797763619610
    UriPermission{ba6b0b6 content://com.android.externalstorage.documents/tree/6664-3431%3AEmulation%2Froms%2F3ds [user 0] [prefix]}
      targetUserId=0 sourcePkg=com.android.externalstorage targetPkg=org.azahar_emu.azahar
      mode=0x3 owned=0x0 global=0x3 persistable=0x3 persisted=0x3 persistedCreate=1797763616612
```

And ~10 s later, `/data/system/urigrants.xml` (Android Binary XML / `ABX`
format, `-rw------- system:system`) contained both records on disk with the
exact same structure as user-picked Dolphin and Eden grants:
`sourcePkg=com.android.externalstorage`, `targetPkg=org.azahar_emu.azahar`,
`prefix=true`, `modeFlags=3`.

#### Cross-version Binder signature notes (Android 12–16)

| Method | Android 12 (API 31–32) | Android 13–15+ (API 33+) | Notes |
| --- | --- | --- | --- |
| `IPackageManager.getPackageUid` | `(String, int, int)` | `(String, long, int)` | Probe `long` overload first, fall back to `int` |
| `IActivityManager.startService` | `(IApplicationThread, Intent, String, boolean, String, String, int)` | Same (7 params on API 31–34; verify on API 35/36) | Reflect by name & parameter count or check trailing `int userId` |
| `IUriGrantsManager.takePersistableUriPermission` | `(Uri, int, String, int)` | `(Uri, int, String, int)` | Stable across Android 10–15 |
| `MANAGE_DOCUMENTS` holder | `com.android.documentsui` or `com.google.android.documentsui` | Same | Resolve dynamically via `IPackageManager` / `PackageManager.getPackagesHoldingPermissions(arrayOf("android.permission.MANAGE_DOCUMENTS"))` |

#### Security hygiene for `SafRelayService`

Because `SafRelayService` must have `android:exported="true"` so
`com.android.documentsui` can call `startService` on it:

- Only act when `intent.data?.authority == "com.android.externalstorage.documents"`
  and a short-lived in-memory nonce (generated by tShop right before invoking
  `SafGrantTool relay` and passed as an extra) matches. That prevents any
  unrelated app on the device from abusing `SafRelayService` to relay arbitrary
  URIs.
- Always call `stopSelf(startId)` in a `finally` block so the service never
  lingers and its owned grant on tShop is released immediately.
- Wait for a brief synchronization signal (e.g. a `CompletableDeferred` completed
  by `SafRelayService` in-process, instead of a fixed `sleep 1`) before running
  Stage 3 (`SafGrantTool take`). Because `SafRelayService` runs inside tShop's
  own process, this handoff takes <20 ms with zero polling.

---

## 2. Filesystem Ownership, Modes & SELinux Hygiene

Android's scoped storage and FUSE/sdcardfs layers enforce **different** group
IDs and modes on internal app data vs external app data. Verified directly on
the AYN Thor (Android 13):

| Location | Owner (`uid:gid`) | Dir mode | File mode | SELinux |
| --- | --- | --- | --- | --- |
| `/data/data/<pkg>/shared_prefs/` | `<appUid>:<appUid>` | `0771` | `0660` (`*.xml`) | `restorecon -R` |
| `/data/data/<pkg>/files/` | `<appUid>:<appUid>` | `0771` or `0700` | `0600` or `0644` | `restorecon -R` |
| `/data/data/<pkg>/cores/` (RetroArch) | `<appUid>:<appUid>` | `0700` | `0755` (`*.so`) | `restorecon -R` |
| `/data/data/<pkg>/info/` (RetroArch) | `<appUid>:<appUid>` | `0700` | `0644` (`*.info`) | `restorecon -R` |
| `/sdcard/Android/data/<pkg>/files/...` | `<appUid>:ext_data_rw` (`gid=1078`) | `2770` (`drwxrws---`) | `0660` (`-rw-rw----`) | Not needed (FUSE) |
| Shared storage (`/storage/emulated/0/...`, `/storage/<UUID>/...`) | Existing parent owner (`media_rw` / `u0_a*`) | Default | Default | Not needed (FUSE/exFAT) |

### Key `RootFs` implementation details

- **Never hardcode `1078` for `ext_data_rw`:** Look up `ext_data_rw` by group
  name (`chown "$UID:ext_data_rw"`), or read the GID from an existing sibling
  under `/sdcard/Android/data/` via `stat -c '%g'` with `ext_data_rw` fallback.
- **Resolve `<appUid>` reliably:** Either pass `ApplicationInfo.uid` from
  `PackageManager` in Kotlin or read `stat -c '%u' /data/data/<pkg>` inside the
  root script.
- **Always `am force-stop <pkg>` before mutating `shared_prefs/*.xml`:**
  Android caches `SharedPreferences` in memory per process and overwrites disk
  on next `apply()`/`commit()`. Even on a fresh install, force-stopping first
  eliminates any race with pre-warmed processes or `ProfileInstallReceiver`.
- **Single batched `sh <cacheScript>` execution:** Per
  [97-ayn-root-research.md](97-ayn-root-research.md), `PServerBinder` truncates
  stdout to one line, drops commands over ~300 characters, and mishandles inline
  shell operators. Always stage files in `context.cacheDir`, run one generated
  shell script via `sh <scriptPath>`, emit a single `OK` or `ERR:<detail>` line,
  and delete staged files in `finally`.

---

## 3. Pre-First-Launch Seeding & Migration Sentinels

The central risk of pre-first-launch config injection (Prototype #2) is an app's
first-run initializer or schema migration detecting a missing sentinel key and
wiping pre-seeded config files. Every prototyped emulator was wiped with
`pm clear`, seeded before launch #1, launched twice (`start → sleep → force-stop
→ start → sleep → force-stop`), and inspected.

### Summary matrix

| Emulator | Pre-launch preservation | Hidden sentinel / gotcha discovered |
| --- | --- | --- |
| **Azahar** (`org.azahar_emu.azahar`) | **100% preserved** across 2 launches | Must set `FirstApplicationLaunch=false` **and** `InputMapping_Migrated=true`, grant `MANAGE_EXTERNAL_STORAGE`, and grant SAF URIs for **both** `CITRA_DIRECTORY` and `game_path`. |
| **Dolphin** (`org.dolphinemu.dolphinemu`) | **100% preserved** across 2 launches | `Dolphin.ini` and `GCPadNew.ini` live in `/sdcard/Android/data/<pkg>/files/Config/` (`<uid>:ext_data_rw`). Dolphin only appends `[Analytics] ID = <uuid>` and leaves every seeded key intact. |
| **RetroArch** (`com.retroarch.aarch64`) | **100% preserved** across 2 launches | `retroarch.cfg` lives in `/sdcard/Android/data/com.retroarch.aarch64/files/retroarch.cfg` (`<uid>:ext_data_rw`). RetroArch expands missing default keys while preserving every pre-seeded key; its first-launch asset extraction does **not** touch pre-populated `cores/` or `info/`. |
| **melonDS** (`me.magnum.melonds` 2.0.1) | **WIPED without sentinel; 100% preserved with sentinel** | **Critical catch:** Without `<long name="last_version" value="<versionCode>" />`, melonDS runs its `0 → 40` migration on launch #1 and **clears `rom_search_dirs` to empty** and resets `soft_input_behaviour`. Seeding `last_version` to `context.versionCode` skips the destructive migration completely. |

### Verified per-emulator file maps & golden schemas

#### A. Azahar (`org.azahar_emu.azahar` / `io.github.rfandango.azahar`)

- **Permissions & grants:**
  - `appops set <pkg> MANAGE_EXTERNAL_STORAGE allow` (suppresses `GrantMissingFilesystemPermissionFragment`)
  - Persisted SAF tree URI for user data folder (`CITRA_DIRECTORY`, e.g. `content://com.android.externalstorage.documents/tree/primary%3AAzahar`)
  - Persisted SAF tree URI for 3DS ROMs folder (`game_path`)
- **`/data/data/<pkg>/shared_prefs/<pkg>_preferences.xml`:**
  ```xml
  <?xml version='1.0' encoding='utf-8' standalone='yes' ?>
  <map>
      <boolean name="FirstApplicationLaunch" value="false" />
      <boolean name="InputMapping_Migrated" value="true" />
      <string name="CITRA_DIRECTORY">content://com.android.externalstorage.documents/tree/primary%3AAzahar</string>
      <string name="game_path">content://com.android.externalstorage.documents/tree/6664-3431%3AEmulation%2Froms%2F3ds</string>
      <boolean name="EmulationMenuSettings_ShowOverlay" value="false" />
  </map>
  ```
- **`<CITRA_DIRECTORY>/config/config.ini`:**
  - Confirmed from `org.citra.citra_emu.features.settings.model.InputMappingSetting`:
    - Engine token is **`engine:gamepad`** (not `engine:android`).
    - Digital key binding: `engine:gamepad,code:<androidKeyCode>` (unquoted, no device GUID).
    - Analog axis binding: `engine:gamepad,axis:<androidAxis>,threshold:0.5,direction:<1|-1>` (**integer** `1` or `-1`, not `+`/`-`).
  - Confirmed from `org.citra.citra_emu.display.SecondaryDisplayLayout`:
    - `0 = NONE`, `1 = TOP_SCREEN`, **`2 = BOTTOM_SCREEN`**, `3 = SIDE_BY_SIDE`, `4 = REVERSE_PRIMARY`, `5 = ORIGINAL`, `6 = HYBRID`, `7 = LARGE_SCREEN`.
  - Golden snippet (dual-screen AYN Thor, Odin Style):
    ```ini
    [Layout]
    layout_option = 2
    secondary_display_layout = 2
    enable_secondary_display = true

    [Controls]
    button_a = engine:gamepad,code:96
    button_b = engine:gamepad,code:97
    button_x = engine:gamepad,code:99
    button_y = engine:gamepad,code:100
    button_l = engine:gamepad,code:102
    button_r = engine:gamepad,code:103
    button_zl = engine:gamepad,code:104
    button_zr = engine:gamepad,code:105
    button_start = engine:gamepad,code:108
    button_select = engine:gamepad,code:109
    dpad_up = engine:gamepad,axis:16,threshold:0.5,direction:-1
    dpad_down = engine:gamepad,axis:16,threshold:0.5,direction:1
    dpad_left = engine:gamepad,axis:15,threshold:0.5,direction:-1
    dpad_right = engine:gamepad,axis:15,threshold:0.5,direction:1
    circlepad_up = engine:gamepad,axis:1,threshold:0.5,direction:-1
    circlepad_down = engine:gamepad,axis:1,threshold:0.5,direction:1
    circlepad_left = engine:gamepad,axis:0,threshold:0.5,direction:-1
    circlepad_right = engine:gamepad,axis:0,threshold:0.5,direction:1
    cstick_up = engine:gamepad,axis:14,threshold:0.5,direction:-1
    cstick_down = engine:gamepad,axis:14,threshold:0.5,direction:1
    cstick_left = engine:gamepad,axis:11,threshold:0.5,direction:-1
    cstick_right = engine:gamepad,axis:11,threshold:0.5,direction:1
    ```
    In Xbox Style (`glyphMode == "swapped"`), swap `button_a`/`button_b` (`97`/`96`) and `button_x`/`button_y` (`100`/`99`) so 3DS A/B/X/Y stay on Nintendo physical positions.
  - **Verification note:** On launch #1, Azahar immediately scanned both microSD (`6664-3431%3AEmulation%2Froms%2F3ds`, parsing full NCSD metadata & icon for *A Link Between Worlds*) and internal storage (`primary%3Atshop_proto_3ds`) with zero setup wizard or folder picker.

#### B. Dolphin (`org.dolphinemu.dolphinemu`)

- **Permissions & grants:** Persisted SAF tree URIs for `<ROMs>/gc` and `<ROMs>/wii`.
- **`/sdcard/Android/data/org.dolphinemu.dolphinemu/files/Config/Dolphin.ini`:**
  ```ini
  [Analytics]
  Enabled = False
  PermissionAsked = True
  [General]
  ISOPath0 = content://com.android.externalstorage.documents/tree/6664-3431%3AEmulation%2Froms%2Fgc
  ISOPath1 = content://com.android.externalstorage.documents/tree/6664-3431%3AEmulation%2Froms%2Fwii
  ISOPaths = 2
  RecursiveISOPaths = True
  [Android]
  ShowInputOverlay = False
  ```
- **`/sdcard/Android/data/org.dolphinemu.dolphinemu/files/Config/GCPadNew.ini`:**
  - Confirmed in Dolphin's `libmain.so` (`Android/Android.cpp` calling `getControllerNumber`): Dolphin formats the device specifier as **`Android/<inputDevice.controllerNumber>/<inputDevice.name>`** — **not** hardcoded `Android/0/...`. On AYN Thor, `ControllerNumber == 1`, yielding `Android/1/Xbox Wireless Controller` or `Android/1/Odin Controller`.
  - Using OR-combined trigger axes (`` `Axis 17+`|`Axis 23+` `` for L, `` `Axis 18+`|`Axis 22+` `` for R) works in both Odin Style (`BRAKE`/`GAS` only) and Xbox Style (`LTRIGGER`/`RTRIGGER` + mirrored `BRAKE`/`GAS`).
  ```ini
  [GCPad1]
  Device = Android/1/Xbox Wireless Controller
  Buttons/A = `Button A`
  Buttons/B = `Button B`
  Buttons/X = `Button X`
  Buttons/Y = `Button Y`
  Buttons/Z = `Button R1`
  Buttons/Start = Start
  Main Stick/Up = `Axis 1-`
  Main Stick/Down = `Axis 1+`
  Main Stick/Left = `Axis 0-`
  Main Stick/Right = `Axis 0+`
  C-Stick/Up = `Axis 14-`
  C-Stick/Down = `Axis 14+`
  C-Stick/Left = `Axis 11-`
  C-Stick/Right = `Axis 11+`
  Triggers/L = `Axis 17+`|`Axis 23+`
  Triggers/R = `Axis 18+`|`Axis 22+`
  Triggers/L-Analog = `Axis 17+`|`Axis 23+`
  Triggers/R-Analog = `Axis 18+`|`Axis 22+`
  D-Pad/Up = `Axis 16-`
  D-Pad/Down = `Axis 16+`
  D-Pad/Left = `Axis 15-`
  D-Pad/Right = `Axis 15+`
  ```

#### C. melonDS (`me.magnum.melonds` 2.0.1)

- **Permissions & grants:** Persisted SAF tree URI for `<ROMs>/nds` (and optionally BIOS dir if custom BIOS files are present).
- **`/data/data/me.magnum.melonds/shared_prefs/me.magnum.melonds_preferences.xml`:**
  - `rom_search_dirs` and `bios_dir` are **`StringSet`s** (`<set>`), not plain `<string>`s.
  - **`last_version`** must be a `<long>` equal to the installed APK's `versionCode` (e.g. `40` for melonDS 2.0.1).
  - `soft_input_behaviour` uses lowercase snake_case (`"hide_system_buttons_when_controller_connected"`).
  ```xml
  <?xml version='1.0' encoding='utf-8' standalone='yes' ?>
  <map>
      <long name="last_version" value="40" />
      <set name="rom_search_dirs">
          <string>content://com.android.externalstorage.documents/tree/6664-3431%3AEmulation%2Froms%2Fnds</string>
      </set>
      <string name="soft_input_behaviour">hide_system_buttons_when_controller_connected</string>
      <boolean name="use_custom_bios" value="false" />
  </map>
  ```
- **Controller bindings file:** `/data/data/me.magnum.melonds/files/controller_config.json`.
- **Verification note:** With `last_version` set, melonDS preserved all preferences across two launches and immediately populated `/data/data/me.magnum.melonds/files/rom_data.json` with all NDS titles from microSD.

#### D. RetroArch AArch64 (`com.retroarch.aarch64`)

- **Permissions:**
  - `appops set com.retroarch.aarch64 MANAGE_EXTERNAL_STORAGE allow`
  - `pm grant com.retroarch.aarch64 android.permission.READ_EXTERNAL_STORAGE`
  - `pm grant com.retroarch.aarch64 android.permission.WRITE_EXTERNAL_STORAGE`
- **Config path:** `/sdcard/Android/data/com.retroarch.aarch64/files/retroarch.cfg` (`<uid>:ext_data_rw`, `0660`).
  ```ini
  menu_driver = "ozone"
  input_overlay_enable = "false"
  rgui_browser_directory = "/storage/6664-3431/Emulation/roms"
  system_directory = "/storage/6664-3431/Emulation/roms/bios"
  menu_swap_ok_cancel_buttons = "true"
  input_autodetect_enable = "true"
  libretro_directory = "/data/user/0/com.retroarch.aarch64/cores/"
  libretro_info_path = "/data/user/0/com.retroarch.aarch64/info"
  ```
- **Core injection (Prototype #4):**
  - Upstream `arm64-v8a` builds at
    `https://buildbot.libretro.com/nightly/android/latest/arm64-v8a/<core>.so.zip`
    plus `https://buildbot.libretro.com/assets/frontend/info.zip`.
  - Extract `.so` into `/data/data/com.retroarch.aarch64/cores/` (`<uid>:<uid>`,
    `0755`, `restorecon -R`) and `.info` into `/data/data/com.retroarch.aarch64/info/`
    (`<uid>:<uid>`, `0644`, `restorecon -R`).
  - **Live boot verification (4/4 cores booted real ROMs on first launch after `pm clear`, zero `dlopen`/SELinux errors):**
    - `snes9x_libretro_android.so` → *ActRaiser (U) [!].smc*
    - `mgba_libretro_android.so` → *Advance Wars 2 - Black Hole Rising.gba*
    - `gambatte_libretro_android.so` → *The Legend of Zelda Oracle of Ages.gbc*
    - `melondsds_libretro_android.so` → *Kirby Super Star Ultra (USA).nds*
  - Note: RetroArch's own downloaded cores are stored `0600`, while `0755` also
    loads cleanly via `dlopen` with `restorecon -R`.

---

## 4. AYN Thor Hardware Controller Capture (Both Modes)

Captured live via `dumpsys input` and `/system/usr/keylayout/Vendor_2020_Product_011*.kl`
while toggling `Settings.System.flip_button_layout` between `0` and `1`:

| Property | Odin / Nintendo Style (`flip_button_layout = 0`) | Xbox Style (`flip_button_layout = 1`) |
| --- | --- | --- |
| `InputDevice.name` | `"Odin Controller"` | `"Xbox Wireless Controller"` |
| `vendorId:productId` | `0x2020:0x0111` (`8224:273`) | `0x2020:0x0112` (`8224:274`) |
| `Descriptor` | `215005827afddf4e97a68b3679bcdfdf7635af91` | `6dc63f813a1022bc62973a1a4c664c4c53b1c2c3` |
| `KeyLayoutFile` | `/system/usr/keylayout/Vendor_2020_Product_0111.kl` | `/system/usr/keylayout/Vendor_2020_Product_0112.kl` |
| `ControllerNumber` | `1` | `1` |
| Left Stick | `AXIS_X` (0), `AXIS_Y` (1) | `AXIS_X` (0), `AXIS_Y` (1) |
| Right Stick | `AXIS_Z` (11), `AXIS_RZ` (14) | `AXIS_Z` (11), `AXIS_RZ` (14) |
| D-Pad | `AXIS_HAT_X` (15), `AXIS_HAT_Y` (16) + `KEYCODE_DPAD_*` (19–22) | `AXIS_HAT_X` (15), `AXIS_HAT_Y` (16) + `KEYCODE_DPAD_*` (19–22) |
| Digital Trigger Keys | `BUTTON_L2` (104), `BUTTON_R2` (105) | `BUTTON_L2` (104), `BUTTON_R2` (105) |
| Analog Trigger Axes | `AXIS_BRAKE` (23, raw 10), `AXIS_GAS` (22, raw 9) **only** | `AXIS_LTRIGGER` (17, raw 10) **and** mirrored `AXIS_BRAKE` (23); `AXIS_RTRIGGER` (18, raw 9) **and** mirrored `AXIS_GAS` (22) |

### Key takeaways from the capture

1. **Android mirrors `LTRIGGER`/`RTRIGGER` to `BRAKE`/`GAS` in Xbox mode, but not vice versa.**
   In Xbox mode, `Motion Ranges` reports all four (`LTRIGGER`, `BRAKE`,
   `RTRIGGER`, `GAS`), which is why Dolphin's manual recorder produces
   `` `Axis 17+`|`Axis 23+` `` (or `&`). In Odin mode, **only** `BRAKE` (23) and
   `GAS` (22) exist. Binding `Axis 23+`/`Axis 22+` (or OR-ing with `17+`/`18+`)
   works identically in both modes.
2. **RetroArch's bundled Xbox autoconfig mismatches the Thor.**
   - Bundled `autoconfig/android/Odin_Controller.cfg` has
     `input_device = "Odin Controller"`, `vendor = 8224`, `product = 273` →
     exact match for Thor Odin Style.
   - Bundled `autoconfig/android/Odin Controller (Xbox).cfg` has `vendor = 8224`,
     `product = 274`, **but** `input_device = "Odin Controller"` instead of
     `"Xbox Wireless Controller"`, causing RetroArch on Thor Xbox Style to fall
     back to generic Xbox or Retroid profiles with mismatched trigger axes.
   - Dropping `/data/data/com.retroarch.aarch64/autoconfig/android/AYN_Thor_Xbox.cfg`
     (`input_device = "Xbox Wireless Controller"`, `input_vendor_id = "8224"`,
     `input_product_id = "274"`, `input_l2_axis = "+6"`, `input_r2_axis = "+7"`,
     `input_b_btn = "96"`, `input_a_btn = "97"`, `input_y_btn = "99"`,
     `input_x_btn = "100"`) gives exact VID+PID+name auto-detection in both modes.

---

## 5. Real-World ROM Folder Edge Case

Inspection of the Thor's microSD card (`/storage/6664-3431/Emulation/roms/`)
revealed an important real-world layout pattern created by ES-DE / Pegasus
scaffolding tools:

- `/storage/6664-3431/Emulation/roms/n3ds/` existed, but contained **only**
  `metadata.pegasus.txt`.
- `/storage/6664-3431/Emulation/roms/3ds/` contained the actual `.3ds` ROMs.

A naive `RomLayoutResolver` that stops at the first existing canonical folder
name (`n3ds`) would wire Azahar to an empty folder while ignoring `3ds/`.
`RomLayoutResolver` should therefore prefer the first matching alias directory
containing at least one non-metadata file (ignoring `metadata*.txt`,
`systeminfo.txt`, and `readme.txt`), falling back to canonical alias order only
when all matching folders are empty.

---

## 6. Remaining Verification Outside the Thor

- **Magisk / KernelSU on Android 14 & 15 (`SuBridge`):** Verify
  `IActivityManager.startService` parameter list on API 34/35/36 and confirm
  `SafGrantTool` works identically under SELinux **Enforcing** when invoked via
  `su -c sh <script>` (since Magisk's `u:r:magisk:s0` / `u:r:su:s0` domain is
  unrestricted, while `SafRelayService` runs inside tShop's normal app domain).
- **Full reboot test of `urigrants.xml`:** On the Thor, `UriGrantsManagerService`
  flushed the relayed grants into `/data/system/urigrants.xml` with identical
  fields to user-granted Dolphin/Eden entries; a full reboot check will confirm
  boot-time reload end-to-end.
