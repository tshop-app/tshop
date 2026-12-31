# 10 — Root-Powered Emulator Auto-Configuration

See the [release reader audit](10-emulator-reader-audit.md) for implementation discrepancies and verification limits.

> Automatically configure newly installed emulators on rooted Android handhelds
> so users have to do as little extremely rote and frustrating configuration work
> as possible: ROM directories, Scoped Storage permissions, savegame placement
> alongside ROMs (never trapped in private app storage), built-in gamepad
> bindings, EmuDeck-standard hotkeys, touch-overlay removal, first-run wizard
> suppression, dual-screen layouts, user-supplied BIOS wiring, and a starter
> RetroArch core pack.

This specification builds on [01-prd.md](01-prd.md),
[02-screens.md](02-screens.md),
[08-controller-button-layout.md](08-controller-button-layout.md),
[96-app-data-injection.md](96-app-data-injection.md),
[97-ayn-root-research.md](97-ayn-root-research.md), and
[98-prototype-this-first.md](98-prototype-this-first.md).

---

## Executive summary

Installing emulators through tShop solves the Obtainium problem, but a fresh
Android handheld still requires hours of repetitive setup before a single game
can boot: navigating Android's folder picker ten times, dismissing setup
wizards, turning off touch overlays, mapping the built-in controller in every
app, copying BIOS files into each emulator's private folder, and downloading
RetroArch cores one by one.

On devices where tShop has **Root Powers** — stock AYN firmware via
`PServiceBridge` (`PServerBinder`) or any Magisk / KernelSU rooted device via
`su` — tShop can reach directly into each newly installed emulator's data
directory and write its configuration immediately after installation.

The design rests on six firm principles:

1. **"Broken without setup" only.** tShop writes only non-opinionated baseline
   configuration required for an emulator to work on a handheld (ROM directory
   wiring, SAF URI grants, co-located savegame directories so saves aren't
   trapped in app-private storage, built-in controller & EmuDeck-standard
   hotkey mappings, hiding on-screen touch controls, skipping onboarding
   wizards, dual-screen layout on dual-screen handhelds, and wiring
   user-supplied BIOS files). It does **not** impose
   opinionated preferences such as widescreen hacks, shaders, or custom
   upscaling sliders. The one deliberate exception is **RetroArch**, where
   downloading an opinionated starter pack of libretro cores is the only way
   RetroArch is usable out of the box.
2. **Plain Kotlin in GitHub — never in the catalog.** Every emulator
   configurator is a readable, auditable Kotlin class living in the open-source
   tShop repository (`postConfigCanApply` + `applyConfig`), one class per
   emulator family. Config scripts and recipes are **never** delivered through
   the remote catalog.
3. **Hard root gate.** If neither `PServiceBridge` nor `su` can perform
   arbitrary root writes (`uid=0`), the feature is unavailable and hidden
   cleanly. tShop does not ship half-working non-root `/sdcard` fallbacks.
4. **Initial install only, fast and silent.** Auto-configuration runs only on a
   fresh install (`wasAlreadyInstalled == false`). Updates **never** touch user
   configuration. Local config writes are fast enough that no extra
   `"Configuring…"` UI step is shown; missing BIOS files are silently ignored;
   config errors never fail or roll back an APK install.
5. **Minimal settings surface.** Only two controls live in Settings (both hidden
   when Root Powers are absent): a **"Configure apps after installing"**
   toggle (ON by default) and the **ROMs folder** picker (with an optional
   dialog to scaffold standard ES-DE folders when an empty folder is chosen).
6. **Zero piracy.** Consistent with [01-prd.md](01-prd.md), tShop never
   distributes or downloads ROMs, BIOS files, firmware, or encryption keys. It
   only detects and wires files the user already placed on their device.

---

## Goals & invariants

1. **Zero remote root execution:** Nothing downloaded from `tshop.dev` or
   `staging.tshop.dev` can specify file paths, shell commands, or config
   mutations executed as root. All root logic is compiled into the open-source
   client APK and auditable on GitHub.
2. **One file per emulator family:** Anyone inspecting GitHub can open a single
   Kotlin file (for example, `AzaharConfigurator.kt`) and see every file, key,
   permission, and SAF URI tShop touches for that emulator family.
3. **Never clobber updates:** Updating an already-installed emulator through
   tShop never modifies its config files, saves, or permissions.
4. **Never break an install:** If any step of `applyConfig` fails, the APK
   remains installed and marked installed in Library. Failures are logged to
   `Talker` and never cause a rollback or retry loop.
5. **Proper Android ownership & SELinux hygiene:** Every directory and file
   created in `/data/data/<pkg>/` or `/sdcard/Android/data/<pkg>/` is `chown`ed
   to the target app's exact `uid:gid`, assigned standard permissions, and
   relabeled via `restorecon` where supported so the app can read and later
   modify its own settings without crashes.
6. **Zero new telemetry:** Consistent with [01-prd.md](01-prd.md), tShop never
   reports which emulators were configured, what ROMs or BIOS files exist on
   disk, or what ROM folder path the user picked.
7. **Web demo stays inert:** On Flutter web/desktop, `hasRootPowers` is always
   `false`, the Settings rows are hidden, and all storage/auto-config platform
   methods are no-op stubs.

### Explicit non-goals for v1

- **Adreno Turnip GPU driver auto-installation:** Deliberately deferred as the
  immediate next feature layered on top of this engine (see
  [Part 6 — Seam for Turnip drivers](#part-6--seam-for-turnip-drivers)).
- **Frontend configuration:** tShop does not write ES-DE, Daijisho, Beacon, or
  Console Launcher configs in v1 (though ROM scaffolding adopts ES-DE's exact
  directory conventions so frontends work effortlessly).
- **Manual re-apply / surgical merge / backup-restore UI:** Initial install
  only in v1.
- **Play Store / `landing` apps:** Emulators distributed as external landing
  links rather than installed by tShop (such as DuckStation and M64Plus FZ Pro
  in the staging catalog) are out of scope for post-install configuration.
- **Non-root / Shizuku fallback:** Shizuku (`uid=2000` `shell`) cannot write
  `/data/data/<pkg>/`. Root write access is a strict prerequisite.

---

## Part 1 — Privilege layer (`RootBridge` & SAF URI grants)

### Unified `RootBridge`

Today tShop has `PServiceBridge.kt`, which talks directly to AYN's stock
`PServerBinder` daemon. This feature generalizes root execution behind a single
`RootBridge` interface with two concrete backends checked in order:

```
PServiceBridge (AYN stock PServerBinder, zero setup)
  → SuBridge (`su -c sh <path>`, Magisk / KernelSU / rooted Android)
  → None (feature hidden & disabled)
```

| Backend | Probe | Caching rule | Notes |
| --- | --- | --- | --- |
| `PServiceBridge` | `exec("id")` contains `uid=0` | Cache positive only; 10 s backoff on failure (existing behavior) | Serialized on `execLock`; always runs via `sh <cacheScript>` to avoid `pservice`'s 300-char, single-line, and inline-operator quirks (`97-ayn-root-research.md`) |
| `SuBridge` | `su -c id` contains `uid=0` (with 20 s timeout on first probe so Magisk/KernelSU grant dialogs can be accepted) | Cache positive only; retry on later explicit probe/restart | Executes the exact same `sh <cacheScript>` contract as `PServiceBridge` |

`PackageScanner.deviceInfo` exposes two fields (superseding `hasPServiceBridge`
while keeping backward compatibility if needed):

- `hasRootPowers: Boolean` (`true` if either `PServiceBridge` or `SuBridge` is
  available)
- `rootBackend: String` (`"pservice"`, `"su"`, or `"none"`)

### `RootFs` — batched, safe filesystem primitives

tShop's main process runs as `untrusted_app` and cannot directly touch
`/data/data/<targetPkg>/`. Rather than writing fragile inline shell logic inside
every configurator, configurators build all config files in normal Kotlin into
tShop's `context.cacheDir`, then commit them through a typed `RootFs` helper:

- **`forceStop(packageName)`** — runs `am force-stop <pkg>` defensively before
  writing.
- **`commitFiles(packageName, targetUid, stagedFiles)`** — takes a list of
  `StagedFile(localFile, destPath, fileMode, dirMode)` and executes **one
  batched shell script** via `RootBridge.runScript`:
  1. Creates missing parent directories (including `/data/data/<pkg>/`,
     `shared_prefs/`, `files/`, or `/sdcard/Android/data/<pkg>/files/` if the
     app has not been launched yet).
  2. Copies each staged file into place.
  3. Runs `chown <targetUid>:<targetUid>` on every created directory and file
     under `/data/data/<pkg>/...`. For `/sdcard/Android/data/<pkg>/...`, uses
     `<targetUid>:ext_data_rw` (GID `1078` on Android 13, verified on Thor),
     with mode `2770` on directories and `0660` on files.
  4. Runs `chmod` (`0700`/`0771` on private dirs, `0660` on `shared_prefs/*.xml`,
     `0600`/`0644` on config files, `0755` on RetroArch `.so` cores).
  5. Runs `restorecon -R` on touched paths under `/data/data/<pkg>/` (ignoring
     non-fatal errors on SELinux Permissive devices).
  6. Cleans up all staged files from `cacheDir` in a `finally` block.
- **`installFileIntoPackage(packageName, targetUid, sourcePath, destPath, fileMode, dirMode)`** —
  copies an arbitrary existing file on disk (such as a user-supplied BIOS/key
  file, downloaded RetroArch core, or future Turnip driver) into the target
  package's directory, applying the same parent-directory creation, `chown`,
  `chmod`, and SELinux relabeling as `commitFiles` while leaving `sourcePath`
  untouched.
- **`grantPermission(packageName, permission)`** — `pm grant <pkg> <perm>`.
- **`allowAppOp(packageName, op)`** — e.g.
  `appops set <pkg> MANAGE_EXTERNAL_STORAGE allow`.

All paths and package names pass strict validation (`isValidPackageName`,
rejecting NUL/newlines) and `shellSingleQuote(...)` before entering any script.

### Persisted SAF `content://` tree URI grants (`SafGrantTool` + `SafRelayService`)

Most modern Android emulators (**Azahar**, **Dolphin**, **melonDS**, **ARMSX2**,
**Eden**, **Cemu**) do not accept raw `/storage/emulated/0/...` paths for game
directories. They store a Storage Access Framework tree URI:

```text
content://com.android.externalstorage.documents/tree/primary%3AROMs%2Fn3ds
content://com.android.externalstorage.documents/tree/9C33-6BBD%3AROMs%2Fn3ds
```

Writing that URI into an emulator's `SharedPreferences` or `config.ini` is
**not enough**: Android's `UriGrantsManagerService` throws
`SecurityException: Permission Denial` unless `<targetPkg>`'s UID holds a live
**persistable URI permission grant** for that tree URI.

Prototype #1 on AYN Thor (Android 13 / API 33) proved that Android's
`UriGrantsManagerService` enforces three constraints that block naive root
calls:

- `IUriGrantsManager.grantUriPermissionFromOwner` throws
  `SecurityException("nice try")` whenever `Binder.getCallingUid()` is not
  `system_server` (`Process.myUid()`), and `newUriPermissionOwner` is
  in-process only (`UriGrantsManagerInternal`).
- `checkGrantUriPermissionUnlocked` explicitly refuses `uid=0` (`ROOT_UID`) and
  `uid=1000` (`SYSTEM_UID`) from issuing grants to
  `com.android.externalstorage.documents`.
- `IActivityManager.grantUriPermission` requires a registered
  `IApplicationThread` (`ProcessRecord`) — bare `app_process` cannot call it —
  and checks `filterAppAccess` (requiring `QUERY_ALL_PACKAGES`, which tShop
  already holds).

To solve this cleanly with **zero Activity launch, zero UI flash, and zero
reboot** (working even for emulators with 0 declared services like Cemu), tShop
uses a verified two-step relay between `SafGrantTool` (bare `app_process`) and
a tiny exported `SafRelayService` inside tShop:

1. **Relay step (`SafGrantTool relay`):** Running initially as `uid=0`,
   `SafGrantTool` resolves the system package holding
   `android.permission.MANAGE_DOCUMENTS` (`com.android.documentsui` or
   `com.google.android.documentsui`), drops to that UID via
   `Os.setgid` + `Os.setuid`, and calls `IActivityManager.startService`
   targeting `tShop/.autoconfig.SafRelayService` with `data = <treeUri>`,
   `extra target_pkg = <targetPkg>`, and
   `FLAG_GRANT_READ_URI_PERMISSION | FLAG_GRANT_WRITE_URI_PERMISSION |
   FLAG_GRANT_PERSISTABLE_URI_PERMISSION | FLAG_GRANT_PREFIX_URI_PERMISSION`.
   (If tShop is backgrounded, `cmd deviceidle tempwhitelist` runs first.)
2. **Re-grant step (`SafRelayService.onStartCommand`):** Running inside tShop's
   own process (real `IApplicationThread`, `QUERY_ALL_PACKAGES`), tShop now
   holds a `STRENGTH_PERSISTABLE` prefix grant for `<treeUri>`. It immediately
   calls `context.grantUriPermission(targetPkg, treeUri, READ | WRITE |
   PERSISTABLE | PREFIX)` and `stopSelf()`. `UriGrantsManagerService` validates
   `checkUriPermissionLocked` (`STRENGTH_PERSISTABLE`) and issues a global
   persistable prefix grant to `<targetPkg>`.
3. **Persist step (`SafGrantTool take`):** Running as `uid=0`, `SafGrantTool`
   calls `IUriGrantsManager.takePersistableUriPermission(treeUri,
   READ | WRITE, targetPkg, 0)`. The grant is live in `UriGrantsManagerService`
   immediately (`mode=0x3 persistable=0x3 persisted=0x3 [prefix]`) and flushed
   to `/data/system/urigrants.xml` on disk (~10 s system debounce).

`SafGrantTool` emits a single-line `OK` or `ERR:<reason>` contract on stdout
(matching `PServiceBridge`'s one-line reply limit). Verified on AYN Thor
(Android 13); Magisk Android 14/15 still needs a pass (see
[Part 7 — Prototype this first](#part-7--prototype-this-first)).

---

## Part 2 — Storage, ROM folder layout & BIOS discovery

### Controller-native ROMs folder chooser

Android's system `ACTION_OPEN_DOCUMENT_TREE` picker is awkward to operate with
a d-pad and varies wildly across handheld ROMs. Because this feature requires
Root Powers, tShop provides a **controller-first folder chooser** inside the
app:

1. **Volume discovery:** Enumerates mounted volumes via Android's
   `StorageManager.storageVolumes` — primary internal storage
   (`/storage/emulated/0`, SAF volume ID `primary`) and any mounted portable
   microSD cards (`/storage/<UUID>`, SAF volume ID `<UUID>`).
2. **Smart suggestions:** Probes common existing folders on each volume
   (`ROMs`, `Roms`, `roms`, `Games`, `ES-DE/ROMs`) and lists any matches at the
   top of the chooser for one-click selection.
3. **D-pad drill-down & creation:** Lets the user browse directories on any
   mounted volume and create a new folder (for example, `ROMs` on their SD
   card).
4. **Persisted state:** Saves `romsRootPath` (POSIX path) and `romsVolumeId`
   (`primary` or SD card UUID) in tShop's local settings store.

### Empty ROMs folder scaffolding dialog

When the user confirms a folder that contains no recognized system subfolders,
tShop shows an optional controller-friendly dialog:

> **Empty ROMs folder**
>
> You picked an empty ROMs folder — should tShop set up standard ROM folders
> for you?
>
> **[Set up folders]** &nbsp; **[Leave empty]**

Choosing **Set up folders** creates the standard lowercase **ES-DE** directory
layout inside `<ROMs>` (so ES-DE and other frontends recognize it immediately):

```text
<ROMs>/
  bios/
  3do/          amiga/        arcade/       atari2600/    dos/
  dreamcast/    fbneo/        gb/           gba/          gbc/
  gc/           genesis/      gamegear/     mame/         mastersystem/
  n3ds/         n64/          nds/          neogeo/       nes/
  pcengine/     pcenginecd/   pico8/        ps2/          ps3/
  psp/          psvita/       psx/          saturn/       scummvm/
  sega32x/      segacd/       snes/         switch/       tg16/
  tg-cd/        virtualboy/   wii/          wiiu/
```

**Frontend naming notes (Cocoon vs. ES-DE):**
- **`arcade`:** ES-DE uses a catch-all `arcade/` folder, whereas Cocoon splits
  arcade ROMs by emulator/board (`mame`, `fbneo`, `cps1`, etc.) with no generic
  `arcade` folder. tShop keeps ES-DE's layout (which already includes `mame`,
  `fbneo`, and `neogeo` alongside `arcade`) and documents the mapping for
  Cocoon users in `server/content/faq.md`.
- **PC Engine / TurboGrafx (`pcengine` / `pcenginecd` vs. `tg16` / `tg-cd`):**
  Android internal shared storage (FUSE) and exFAT/FAT32 microSD cards do not
  support symlinks. Following EmuDeck / ES-DE (decision on #161), tShop keeps
  `pcengine` and `pcenginecd` and also scaffolds and accepts `tg16` and `tg-cd`
  as separate folders/aliases rather than symlinking.

### ROM subfolder alias resolution (`RomLayoutResolver`)

Users who already have a ROMs folder may not follow ES-DE's exact directory
names. `RomLayoutResolver` resolves each `SystemId` by checking existing
subdirectories under `<ROMs>` case-insensitively against a prioritized alias
list (preferring ES-DE canonical names first):

| `SystemId` | Canonical ES-DE name | Accepted existing aliases (case-insensitive) |
| --- | --- | --- |
| `N3DS` | `n3ds` | `n3ds`, `3ds`, `nintendo 3ds` |
| `NDS` | `nds` | `nds`, `ds`, `nintendo ds` |
| `GC` | `gc` | `gc`, `gamecube`, `ngc` |
| `WII` | `wii` | `wii`, `nintendo wii` |
| `WIIU` | `wiiu` | `wiiu`, `wii u`, `nintendo wii u` |
| `PSX` | `psx` | `psx`, `ps1`, `playstation`, `playstation 1` |
| `PS2` | `ps2` | `ps2`, `playstation 2` |
| `PS3` | `ps3` | `ps3`, `playstation 3` |
| `PSP` | `psp` | `psp`, `playstation portable` |
| `PSVITA` | `psvita` | `psvita`, `vita`, `ps vita` |
| `DREAMCAST` | `dreamcast` | `dreamcast`, `dc` |
| `SATURN` | `saturn` | `saturn`, `sega saturn` |
| `N64` | `n64` | `n64`, `nintendo 64` |
| `SWITCH` | `switch` | `switch`, `nswitch`, `nintendo switch` |
| `GBA` | `gba` | `gba`, `game boy advance` |

`resolveSystem(SystemId)` returns a `ResolvedFolder(posixPath, volumeId, relativePath, safTreeUri, exists)`. When multiple aliases exist side by side (e.g. an empty `n3ds/` containing only `metadata.pegasus.txt` alongside a populated `3ds/` containing actual `.3ds` ROMs, observed on real ES-DE/Pegasus microSD setups), `RomLayoutResolver` prefers the first matching folder that contains non-metadata files (ignoring `metadata*.txt`, `systeminfo.txt`, and `readme.txt`) before falling back to alias order. If no matching subfolder exists yet, it returns the canonical ES-DE subfolder path and creates that single directory before granting its SAF URI so the emulator starts cleanly with a valid folder.

### User-supplied BIOS & keys discovery (`BiosScanner`)

`BiosScanner` looks for user-supplied system files in:

1. `<ROMs>/bios` (case-insensitive match for `bios` / `BIOS`)
2. Fallback: `<ROMs-parent>/BIOS` (case-insensitive sibling folder, common on
   existing ES-DE microSD setups where `ROMs/` and `BIOS/` sit side by side)

Matching rules:

- **Filename matching (case-insensitive):** Matches standard BIOS and key
  filenames directly inside the BIOS folder — including PS2 (`SCPH-*.bin` /
  `ps2_*.bin`), PS1 (`scph5500.bin`, `scph5501.bin`, `scph5502.bin`,
  `scph1001.bin`), NDS (`bios7.bin`, `bios9.bin`, `firmware.bin`), Dreamcast
  (`dc_boot.bin`, `dc_flash.bin`), Saturn (`sega_101.bin`, `mpr-17933.bin`),
  GBA (`gba_bios.bin`), GB/GBC, Sega CD, TurboGrafx-CD (`syscard3.pce`), Neo
  Geo (`neogeo.zip`), Switch (`prod.keys`, `title.keys`), and Wii U
  (`keys.txt`). No hashing is required.
- **Silent-ignore contract:** If a BIOS or key file is not found, the
  configurator silently skips wiring it. tShop never displays missing-BIOS
  warnings, error badges, or prompts.

### Savegame placement policy (co-located with ROMs)

On modern Android, many emulators default to storing savegames inside
`/sdcard/Android/data/<pkg>/files/` or `/data/data/<pkg>/` — directories that
Android blocks from user file managers / sync tools and **wipes on uninstall**.
To make saves trivial to back up (and prepare cleanly for a future tShop
savegame backup service), every configurator configures savegames (and save
states where supported cleanly) to live **with the ROMs** whenever the emulator
supports it:

1. **Directly alongside each ROM file (preferred where native):**
   - **RetroArch:** `savefiles_in_content_dir = "true"`,
     `savestates_in_content_dir = "true"`, `sort_savefiles_enable = "false"`,
     `sort_savestates_enable = "false"` (writes `.srm`/`.sav` and `.state*`
     beside every ROM in `<ROMs>/<system>/`).
   - **melonDS / WatermelonDS:** `use_rom_dir = true` and
     `save_state_location = "save_dir"` (writes `.sav` and save states beside
     each `.nds` ROM in `<ROMs>/nds/`).
2. **Co-located save/data subfolder inside `<ROMs>/<system>/` (for memory-card,
   Memory Stick, and emulated-NAND consoles):**
   Console emulators that manage structured multi-game filesystems (`sdmc/`,
   `mlc01/`, `PSP/SAVEDATA/`, `memcards/`, GCI folders) cannot drop bare files
   next to each ISO without breaking emulated filesystem layouts or cluttering
   ROM lists. Instead, tShop points their save/user data root into the same
   system ROM folder so backing up `<ROMs>` (or `<ROMs>/<system>`) captures
   both ROMs and saves:
   - **Azahar:** `CITRA_DIRECTORY` → `<ROMs>/n3ds/saves` (holds `sdmc/`,
     `nand/`, `states/`, `config/`).
   - **PPSSPP:** `memstick_dir.txt` → `<ROMs>/psp` (PPSSPP creates a single
     `PSP/` folder inside it, placing `PSP/SAVEDATA/` and `PSP/PPSSPP_STATE/`
     right beside the PSP ROMs).
   - **ARMSX2:** `systemDir` → `<ROMs>/ps2/saves` (holds `memcards/`,
     `sstates/`, and `PCSX2-Android.ini`).
   - **Cemu:** `storageSettings.customRootUri` → `<ROMs>/wiiu/saves` (Cemu
     0.5.2 natively auto-syncs `mlc01/usr/save` to the custom SAF root).
   - **Dolphin:** `GCIFolderAPath` →
     `<ROMs>/gc/saves` (per-game `.gci` files) and `NANDRootPath` →
     `<ROMs>/wii/saves` (*verify external path enforcement on device*).
   - **Flycast Dual Screen:** `home_directory` pref → `<ROMs>/dreamcast/saves`
     (holds `emu.cfg` and `data/` with VMUs + savestates, *verify on device*).
   - **Eden:** `nand_directory` / `sdmc_directory` in `config.ini` →
     `<ROMs>/switch/saves/nand` & `sdmc` (*verify on device*; if Eden Android
     hardcodes `Android/data`, document
     `/sdcard/Android/data/<pkg>/files/nand/user/save/` for future backup
     support).

**Pre-existing savegame safety check (never orphan saves on reinstall):**
Normally Android wipes `/data/data/<pkg>/` and `/sdcard/Android/data/<pkg>/` on
uninstall, **except** in three real cases:
1. Apps declaring `android:hasFragileUserData="true"` (verified on **Dolphin**
   `2609-398`), where Android prompts *"Keep app data"* on uninstall and
   preserves `/sdcard/Android/data/<pkg>/` across reinstalls.
2. Emulators whose default or common user folder lives on shared storage
   outside `Android/data` (e.g. `/storage/emulated/0/RetroArch/saves|states`,
   `/storage/emulated/0/PSP/SAVEDATA|PPSSPP_STATE`,
   `/storage/emulated/0/dolphin-emu/GC|Wii`).
3. Users who manually restored app data before reinstalling through tShop.

Therefore, before redirecting any emulator's save path, every configurator
probes that emulator's default save locations (both app-private
`/sdcard/Android/data/<pkg>/files/...` and common shared-storage defaults) via
`RootFs`. **If any existing save files are found**, the configurator leaves the
save-location settings untouched (e.g. skipping `savefiles_in_content_dir` /
`savestates_in_content_dir`, `GCIFolderAPath` / `NANDRootPath`,
`memstick_dir.txt`, `systemDir`, `customRootUri`, `home_directory`, or
`CITRA_DIRECTORY` redirection) so a user reinstalling an emulator never thinks
their saves disappeared.

---

## Part 3 — Kotlin configurator architecture

### Prominent, auditable package layout in GitHub

All auto-configuration logic lives in one dedicated Kotlin package so users and
contributors can inspect every single file tShop writes as root directly on
GitHub:

```text
client/android/app/src/main/kotlin/dev/anais/tshop/autoconfig/
  EmulatorConfigurator.kt         # Core interface, PostConfigContext, PostConfigResult
  AutoConfigRegistry.kt           # Ordered registry & runner (one class per emulator family)
  RootBridge.kt                   # Unified PServiceBridge -> SuBridge backend
  RootFs.kt                       # Batched staging, mkdir, chown, chmod, restorecon, pm/appops
  SafGrantTool.kt                 # app_process root entry point (documentsui UID relay + takePersistableUriPermission)
  SafRelayService.kt              # Tiny exported Service in tShop relaying SAF grants via grantUriPermission
  DeviceProfile.kt                # Live InputDevice, ControllerLayout, displays, capabilities, SoC
  RomLayoutResolver.kt            # Storage volume enumeration, ES-DE scaffolding, alias & URI builder
  BiosScanner.kt                  # Case-insensitive filename BIOS/key discovery
  RetroArchCoreFetcher.kt         # Libretro buildbot arm64-v8a core & info downloader
  emulators/
    AzaharConfigurator.kt         # Azahar + Azahar RF
    RetroArchConfigurator.kt      # RetroArch (AArch64) + opinionated core pack & controller configs
    DolphinConfigurator.kt        # Dolphin + WiiDS
    PpssppConfigurator.kt         # PPSSPP + PPSSPP Duo
    MelonDsConfigurator.kt        # melonDS + WatermelonDS
    Armsx2Configurator.kt         # ARMSX2
    EdenConfigurator.kt           # Eden + Eden Duo + Eden DS
    CemuConfigurator.kt           # Cemu + Cemu Plus
    FlycastConfigurator.kt        # Flycast Dual Screen
```

### Configurator contract

Every emulator family implements one concise interface:

```kotlin
interface EmulatorConfigurator {
    /** Stable identifier for logs and unit tests (e.g. "azahar"). */
    val id: String

    /**
     * Returns true when this configurator owns [context.packageName] and can
     * safely configure the installed app on the current device.
     */
    fun postConfigCanApply(context: PostConfigContext): Boolean

    /**
     * Writes baseline configuration, grants required permissions/SAF URIs, and
     * wires any user-supplied BIOS files found on storage.
     */
    suspend fun applyConfig(context: PostConfigContext): PostConfigResult
}
```

**One class per emulator family:** `AutoConfigRegistry` selects the single
matching configurator for an installed package. A JVM unit test enforces that
no two configurators return `true` from `postConfigCanApply` for the same
package name. Hardware-specific differences (such as dual-screen AYN Thor
layouts) live cleanly inside that emulator family's single class via
`context.device`.

### `PostConfigContext` & two-layer device/controller matching

```kotlin
data class PostConfigContext(
    val packageName: String,
    val versionCode: Long,
    val versionName: String,
    val targetUid: Int,
    val device: DeviceProfile,
    val storage: RomStorageContext,
    val root: RootFs,
    val saf: SafGranter,
    val http: AutoConfigHttpClient,
)
```

`DeviceProfile` combines **live runtime introspection** (works on any rooted
handheld) with **named hardware flags** (only where hardware quirks cannot be
inferred generically):

1. **Live gamepad introspection (Layer 1):**
   - Active built-in `InputDevice` snapshot from `InputManager` (device name,
     descriptor, `vendorId`, `productId`, supported motion axes — specifically
     whether triggers report `AXIS_LTRIGGER`/`AXIS_RTRIGGER` vs
     `AXIS_BRAKE`/`AXIS_GAS`).
   - Live `ControllerLayoutSnapshot` from `ControllerLayoutMonitor`
     ([08-controller-button-layout.md](08-controller-button-layout.md)):
     knows whether the built-in pad is in **Odin/Nintendo Style**
     (`flip_button_layout == 0`, `0x2020:0x0111`, `"Odin Controller"`,
     `GAS`/`BRAKE` triggers) or **Xbox Style** (`flip_button_layout == 1`,
     `0x2020:0x0112`, `"Xbox Wireless Controller"`, `LTRIGGER`/`RTRIGGER`
     triggers, swapped ABXY).
2. **Display & capability introspection (Layer 1):**
   - `capabilities` from `DeviceCapabilities` (`ayn-thor`, `retroid-pocket`,
     `dual-screen`, `high-ram`, `touchscreen`).
   - Non-private `Display` list with pixel dimensions, density, and primary vs
     secondary display IDs (used to configure dual-screen emulators cleanly).
   - SoC / GPU metadata (`Build.SOC_MODEL`, `ro.hardware.egl` / OpenGL ES
     renderer string when cached) — primarily preparing the seam for Turnip
     drivers later.
3. **Named handheld helpers (Layer 2):**
   - `device.isAynThor`, `device.isRetroidPocket`, `device.isDualScreen`,
     derived from `DeviceCapabilities` + build properties.

**Controller binding rule across emulators:**

- Where an emulator supports **device-agnostic Android keycode bindings**
  (e.g. Azahar `engine:gamepad`, PPSSPP standard Android keycodes, RetroArch
  autoconfig), bind generically by Android `KeyEvent` keycodes and axis IDs so
  flipping AYN Quick Settings or connecting another gamepad continues working.
- Where an emulator requires an **exact Android `InputDevice` name and
  controller number** (e.g. Dolphin's
  `Device = Android/<controllerNumber>/<name>` — `Android/1/...` on AYN Thor,
  not hardcoded `Android/0/...`), populate both dynamically from
  `context.device.activeGamepad` at configure time.
- Align confirm/cancel semantics (`menu_swap_ok_cancel_buttons` in RetroArch,
  face-button swap in Azahar) to the user's active `ControllerLayoutSnapshot`
  so navigating emulator menus and in-game face buttons match the handheld's
  physical layout.

---

## Part 4 — Wave 1 emulator blueprints

The Wave 1 roster is drawn directly from the rehosted emulators currently in
tShop's staging catalog (`staging.tshop.dev`). Exact config keys marked *(verify
on device)* are validated during the Phase 1 prototype before shipping.

### Standard EmuDeck hotkey convention

To keep muscle memory consistent with Steam Deck / EmuDeck, every Wave 1
configurator encodes the controller hotkey combos from EmuDeck's standard
hotkey layout (`https://emudeck.github.io/controls-and-hotkeys/steamos/hotkeys`)
wherever the Android emulator natively supports them.

**Explicitly excluded:** SteamOS / Game Mode global shortcuts (`Steam + ...`,
`...` / QAM), stick-click and back-paddle buttons (`L3`, `R3`, `L4`, `R4`,
`L5`, `R5` — many Android handhelds lack them or have poor stick clicks),
trackpad radial or touch menus, light-gun Steam Input profiles, and
desktop-only `Toggle Full Screen` bindings. Every configured hotkey uses only
the universal standard Xbox button set (`A`, `B`, `X`, `Y`, `D-Pad`, `L1`,
`R1`, `L2`, `R2`, `Start`, `Select`).

**Shared baseline chords across emulators:**

| Action | Standard chord | Notes / exceptions |
| --- | --- | --- |
| Quick Menu / Pause Menu | `Select + D-Pad Down` | Substituted for EmuDeck's `Select + R3` / `L3 + R3` (no `L3`/`R3` required; native RetroArch `input_menu_toggle_gamepad_combo = "9"`). Flycast uses `Select` (Dreamcast). |
| Save State | `Select + R1` | — |
| Load State | `Select + L1` | — |
| Next Save State Slot | `Start + R1` | RetroArch: `Select + D-Pad Right` (single global hotkey modifier) |
| Previous Save State Slot | `Start + L1` | RetroArch: `Select + D-Pad Left` |
| Fast Forward | `Select + R2` | Dolphin: `Start + R2` (Hold Fast Forward); `Select + R2` / `L2` adjust emulation speed |
| Rewind / Slow Motion | `Select + L2` | Rewind in RetroArch & PPSSPP; Slow Motion in ARMSX2; Decrease Speed in Dolphin |
| Pause / Play | `Select + A` | — |
| Screenshot | `Select + B` | — |
| Stop / Exit Emulation | `Select + Start` | — |

*(EmuDeck's dedicated Reset chord `Select + L3` is omitted to avoid relying on
`L3`; Reset remains one tap away inside the Quick Menu.)*

**Android implementation rules for hotkeys:**

- **Face-button positions (`A`/`B`/`X`/`Y`):** EmuDeck's chart follows Xbox /
  Steam Deck physical positions (`A` = South, `B` = East, `X` = West,
  `Y` = North). Configurators resolve face-button hotkey codes through
  `DeviceProfile.controllerLayout` (`ControllerLayoutSnapshot`) so physical
  South/East/West/North chords stay consistent regardless of whether an AYN
  handheld is set to Odin/Nintendo Style or Xbox Style.
- **Native support only (no Steam Input layer):** On SteamOS, EmuDeck uses
  Steam Input to synthesize keyboard chords for emulators that lack native
  controller-chord hotkeys (Citra, melonDS, Cemu). On Android there is no Steam
  Input layer, so each configurator binds every EmuDeck hotkey that the Android
  emulator natively supports via controller chords and silently omits actions
  the emulator cannot bind as a chord — **never** assigning a single gameplay
  button to a destructive hotkey like Exit or Reset.

### 1. Azahar family (`AzaharConfigurator`)

- **Packages:** `org.azahar_emu.azahar` (Azahar),
  `io.github.rfandango.azahar` (Azahar RF)
- **Why it's painful today:** Forces a multi-step onboarding wizard asking for
  a User Data folder and Games folder via SAF, defaults to on-screen touch
  controls, has unmapped/awkward defaults on handhelds, and needs dual-screen
  layout configuration on the AYN Thor.
- **What `applyConfig` does:**
  1. Grants `MANAGE_EXTERNAL_STORAGE` via `appops` and persisted SAF tree URI
     permissions for both the Azahar user data / saves folder
     (`<ROMs>/n3ds/saves`, assigned to `CITRA_DIRECTORY` so 3DS `sdmc/` saves
     and `states/` live alongside the 3DS ROMs instead of private app storage)
     and `<ROMs>/n3ds` (`game_path`, resolved via `RomLayoutResolver`).
  2. Writes `org.azahar_emu.azahar_preferences.xml` (verified on device):
     - `FirstApplicationLaunch = false` (skips onboarding wizard)
     - `InputMapping_Migrated = true` (prevents input migration from running)
     - `CITRA_DIRECTORY = <n3dsSavesTreeUri>`
     - `game_path = <n3dsTreeUri>`
     - `EmulationMenuSettings_ShowOverlay = false` (disables touch overlay)
  3. Writes `<ROMs>/n3ds/saves/config/config.ini` (verified on device & from
     disassembled staging APK `2127.1.1`):
     - `[Controls]`: uses **`engine:gamepad`** (device-agnostic):
       `engine:gamepad,code:<keyCode>` for digital buttons (`BUTTON_A/B/X/Y`
       aligned to `ControllerLayoutSnapshot`, `L1/R1`, `L2/R2`, `Start/Select`)
       and `engine:gamepad,axis:<axis>,threshold:0.5,direction:<1|-1>` (integer
       direction) for Circle Pad (`X`/`Y`), C-Stick (`Z`/`RZ`), and hat D-pad
       (`HAT_X`/`HAT_Y` or `DPAD_*` keycodes).
     - **EmuDeck hotkeys (Citra / 3DS):** Azahar 2127.1.1 natively supports
       `hotkey_enable` chorded hotkeys directly in `config.ini` `[Controls]`
       (verified from `Hotkey.smali` and `libcitra-android.so`):
       - `hotkey_enable`: `Select`
       - `hotkey_quicksave`: `R1` (`Select + R1`)
       - `hotkey_quickload`: `L1` (`Select + L1`)
       - `hotkey_turbo_toggle`: `R2` (`Select + R2`)
       - `hotkey_pause_resume`: `A` (`Select + A`)
       - `hotkey_close`: `Start` (`Select + Start`)
       - `hotkey_swap`: `X` (`Select + X`, Swap Screens)
       - `hotkey_cycle_layout`: `Y` (`Select + Y`, Toggle Screen Layout)
       *(Note: EmuDeck's Citra table also lists Load Amiibo `Start + D-Pad
       Right`, which Azahar Android does not currently expose in `Hotkey.smali`
       — silently omitted.)*
     - `[Layout]`: when `device.isDualScreen` (e.g. AYN Thor), writes
       `layout_option = 1` (Single Screen Only on top display),
       `secondary_display_layout = 2` (`SecondaryDisplayLayout.BOTTOM_SCREEN`),
       and `enable_secondary_display = true`.

### 2. RetroArch (AArch64) (`RetroArchConfigurator`)

- **Packages:** `com.retroarch.aarch64`
- **Why it's painful today:** RetroArch is the single biggest time-sink in the
  RGC guide — it ships with zero cores, defaults to the phone-oriented `glui`
  menu and giant touch overlay, doesn't know where ROMs or BIOS live, has
  inverted menu confirm/cancel on many handhelds, has no EmuDeck hotkeys out of
  the box, and has notorious per-system controller & polling gotchas (N64,
  Saturn, 6-button Genesis).
- **What `applyConfig` does (fast local phase — runs synchronously):**
  1. Grants storage permissions (`MANAGE_EXTERNAL_STORAGE` via `appops` +
     `READ_EXTERNAL_STORAGE` / `WRITE_EXTERNAL_STORAGE` via `pm grant`).
  2. Writes `/sdcard/Android/data/com.retroarch.aarch64/files/retroarch.cfg`
     (owner `<uid>:ext_data_rw`, verified preserved across first launch &
     restart):
     - `rgui_browser_directory` → `<ROMs>` root
     - `system_directory` → `<ROMs>/bios` (instant BIOS wiring for every core
       without duplicating files!)
     - `savefiles_in_content_dir = "true"`, `savestates_in_content_dir = "true"`,
       `sort_savefiles_enable = "false"`, `sort_savestates_enable = "false"`
       (saves `.srm`/`.sav` and `.state*` right alongside each ROM file in
       `<ROMs>/<system>/`, never trapped inside private app storage)
     - `input_overlay_enable = "false"` (hide touch controls)
     - `menu_driver = "ozone"` (controller-first console UI instead of mobile
       touch `glui`)
     - `menu_swap_ok_cancel_buttons` synced to `ControllerLayoutMonitor` so
       menu confirm/back match the handheld's physical setting
     - `input_autodetect_enable = "true"` + on AYN Thor, writes
       `/data/data/com.retroarch.aarch64/autoconfig/android/AYN_Thor_Xbox.cfg`
       (`input_device = "Xbox Wireless Controller"`, `input_vendor_id = "8224"`,
       `input_product_id = "274"`, `input_l2_axis = "+6"`,
       `input_r2_axis = "+7"`) because RetroArch's bundled
       `Odin Controller (Xbox).cfg` has the wrong `input_device` name
       (`"Odin Controller"`). Bundled `Odin_Controller.cfg` (`8224`/`273`,
       `input_l2_axis = "+8"`, `input_r2_axis = "+9"`) already matches
       Odin/Nintendo mode cleanly; on Thor, tShop also writes
       `AYN_Thor_Odin.cfg` (or pairs trigger hotkeys into both Thor autoconfigs)
       so trigger-based hotkeys (`Select + L2` / `Select + R2`) continue working
       if the user flips Quick Settings between Odin and Xbox styles.
     - `libretro_directory` → `/data/user/0/com.retroarch.aarch64/cores/`
     - `libretro_info_path` → `/data/user/0/com.retroarch.aarch64/info`
     - **EmuDeck hotkeys (`retroarch.cfg` + Android autoconfig):** Encodes the
       full EmuDeck RetroArch hotkey set using Android `KeyEvent` keycodes and
       hat directions (`h0*`), keeping `rewind_enable = "false"` by default
       (matching EmuDeck so heavy cores are not slowed down, while keeping
       `Select + L2` ready whenever the user enables rewind):

       | Action | Chord | RetroArch config key | Android binding |
       | --- | --- | --- | --- |
       | Hotkey Enable | `Select` | `input_enable_hotkey_btn` | `"109"` (`KEYCODE_BUTTON_SELECT`) |
       | Quick Menu | `Select + D-Pad Down` | `input_menu_toggle_btn` + `input_menu_toggle_gamepad_combo` | `"h0down"` + `"9"` (`Down + Select`) |
       | Save State | `Select + R1` | `input_save_state_btn` | `"103"` (`KEYCODE_BUTTON_R1`) |
       | Load State | `Select + L1` | `input_load_state_btn` | `"102"` (`KEYCODE_BUTTON_L1`) |
       | Next Save State Slot | `Select + D-Pad Right` | `input_state_slot_increase_btn` | `"h0right"` |
       | Previous Save State Slot | `Select + D-Pad Left` | `input_state_slot_decrease_btn` | `"h0left"` |
       | Fast Forward (Toggle) | `Select + R2` | `input_toggle_fast_forward_axis` (or `_btn` for digital triggers) | Active gamepad R2 (`"+7"` Thor Xbox, `"+9"` Thor Odin) |
       | Rewind | `Select + L2` | `input_rewind_axis` (or `_btn` for digital triggers) | Active gamepad L2 (`"+6"` Thor Xbox, `"+8"` Thor Odin) |
       | Pause / Play | `Select + A` | `input_pause_toggle_btn` | Physical South face button (`"96"` Xbox / `"97"` Odin) |
       | Screenshot | `Select + B` | `input_screenshot_btn` | Physical East face button (`"97"` Xbox / `"96"` Odin) |
       | Toggle FPS Display | `Select + X` | `input_fps_toggle_btn` | Physical West face button (`"99"` Xbox / `"100"` Odin) |
       | Swap Disc (Next Disc) | `Select + Y` | `input_disk_next_btn` | Physical North face button (`"100"` Xbox / `"99"` Odin) |
       | Toggle Runahead | `Select + D-Pad Up` | `input_runahead_toggle_btn` | `"h0up"` |
       | Stop / Exit Emulation | `Select + Start` | `input_exit_emulator_btn` | `"108"` (`KEYCODE_BUTTON_START`) |

       *(Note: RetroArch only applies `autoconfig` bindings for keys left
       `"nul"` in `retroarch.cfg`. On AYN Thor, place the mode-dependent face
       button and L2/R2 trigger hotkey keys in `AYN_Thor_Xbox.cfg` and
       `AYN_Thor_Odin.cfg` while leaving them `"nul"` in `retroarch.cfg` —
       verify autoconfig hotkey precedence on device — so switching Thor
       Controller Style updates hotkeys automatically with zero reconfiguration.)*
  3. Writes essential non-opinionated core overrides / controller remaps
     (`.opt` / `.cfg` / `.rmp`) for every core in the starter pack where
     defaults are broken on a standard handheld:
     - **N64 (`Mupen64Plus-Next`):** `input_poll_type_behavior = "0"` (Early
       polling — fixes the RGC-documented Android frontend launch bug where N64
       inputs stop registering), plus sane C-button mapping to right stick and
       Z trigger on L2.
     - **Sega Saturn (`Beetle Saturn`) & 6-button Genesis (`Genesis Plus GX`):**
       Standard 6-button layout (`Y/B/A` → `A/B/C`, `L1/X/R1` → `X/Y/Z`) so
       fighting games and 6-button titles are playable out of the box.
     - **Nintendo DS (`melonDS DS`):** Encodes EmuDeck's non-`L3` DS core
       controller hotkeys in `melonDS DS.rmp`: Blow Mic → `L2`, Toggle Screen
       Layout → `R2`.
     - **All other starter cores:** Clean 1:1 RetroPad controller remaps
       matched to the handheld's physical face-button layout so every single
       system works on first launch.
- **Opinionated Starter Core Pack (`RetroArchCoreFetcher`):**
  - Downloads `arm64-v8a` cores directly from upstream libretro buildbot
    (`https://buildbot.libretro.com/nightly/android/latest/arm64-v8a/<core>.so.zip`)
    plus `info.zip` (`https://buildbot.libretro.com/assets/frontend/info.zip`).
    Because downloads go directly to upstream libretro buildbot (never tShop),
    this respects Privacy Mode automatically.
  - Extracts `.so` files into `/data/data/com.retroarch.aarch64/cores/`
    (`chown <uid>:<uid>`, `chmod 0755`) and `.info` files into `info/`.
  - **Execution timing:** Local `retroarch.cfg`, permissions, and remaps apply
    immediately (<150 ms). Core downloads run in an async background coroutine
    with bounded concurrency and timeouts so a slow or offline buildbot never
    blocks or fails the RetroArch APK install (if offline, RetroArch is still
    installed and fully configured minus the downloaded cores).
  - **Starter Core Pack list (aligned to the RGC guide):**

| System(s) | Core (`arm64-v8a`) |
| --- | --- |
| NES / Famicom | `nestopia_libretro_android.so` |
| SNES | `snes9x_libretro_android.so` |
| Game Boy / Color | `gambatte_libretro_android.so` |
| Game Boy Advance | `mgba_libretro_android.so` |
| Master System / Genesis / Sega CD / Game Gear | `genesis_plus_gx_libretro_android.so` |
| Sega 32X | `picodrive_libretro_android.so` |
| PC Engine / TurboGrafx-16 / CD | `mednafen_pce_libretro_android.so`, `mednafen_pce_fast_libretro_android.so` |
| Arcade / Neo Geo | `fbneo_libretro_android.so` |
| Arcade (all-around) | `mame2003_plus_libretro_android.so` |
| Virtual Boy | `mednafen_vb_libretro_android.so` |
| PlayStation 1 | `swanstation_libretro_android.so` |
| Nintendo 64 | `mupen64plus_next_gles3_libretro_android.so` |
| Sega Saturn | `mednafen_saturn_libretro_android.so` |
| Sega Dreamcast | `flycast_libretro_android.so` |
| Nintendo DS | `melondsds_libretro_android.so` |
| DOS | `dosbox_pure_libretro_android.so` |
| Commodore Amiga | `puae_libretro_android.so` |
| ScummVM | `scummvm_libretro_android.so` |
| Atari 2600 | `stella_libretro_android.so` |
| 3DO | `opera_libretro_android.so` |

### 3. Dolphin family (`DolphinConfigurator`)

- **Packages:** `org.dolphinemu.dolphinemu` (Dolphin),
  `io.github.maddex712.wiids` (WiiDS)
- **What `applyConfig` does:**
  1. Grants `MANAGE_EXTERNAL_STORAGE` via `appops` and persisted SAF tree URIs
     for `<ROMs>/gc` and `<ROMs>/wii`.
  2. Writes `/sdcard/Android/data/<pkg>/files/Config/Dolphin.ini` (owner
     `<uid>:ext_data_rw`, verified on device): populates `[Analytics]`
     `Enabled = False`, `PermissionAsked = True`; `[General]` `ISOPath0`,
     `ISOPath1`, `ISOPaths = 2`, `RecursiveISOPaths = True`; `[Android]`
     `ShowInputOverlay = False`; and `[Core]` save redirection (keys verified
     in `libmain.so` / `StringSetting.smali`, *verify external path writes on
     device*): `SlotA = 8` (GCI Folder — per-game `.gci` files),
     `GCIFolderAPath = <ROMs>/gc/saves`, and under `[General]`
     `NANDRootPath = <ROMs>/wii/saves` so GameCube & Wii saves live alongside
     their ROMs instead of `/sdcard/Android/data/<pkg>/files/`.
  3. Writes `Config/GCPadNew.ini` for Port 1 bound to
     `Device = Android/<controllerNumber>/<liveInputDeviceName>` (verified:
     Dolphin uses `InputDevice.getControllerNumber()`, so Thor is
     `Android/1/Xbox Wireless Controller` or `Android/1/Odin Controller`, not
     `Android/0/...`) with GameCube A/B/X/Y, D-pad (`Axis 15`/`16`), Main Stick
     (`Axis 0`/`1`), C-Stick (`Axis 11`/`14`), Start, Z (`Button R1`), and
     triggers `` `Axis 17+`|`Axis 23+` `` (L) / `` `Axis 18+`|`Axis 22+` `` (R)
     so triggers work in both Thor Xbox (`LTRIGGER`/`RTRIGGER` + mirrored
     `BRAKE`/`GAS`) and Odin (`BRAKE`/`GAS` only) modes.
  4. Writes `Config/Hotkeys.ini` (bound to the same dynamic
     `Device = Android/<controllerNumber>/<liveInputDeviceName>` and dual
     trigger axis expressions) with EmuDeck's Dolphin hotkeys *(verify which
     `Hotkeys.ini` entries Dolphin Android honors on device)*:
     - `Save State/Save to Selected Slot`: `Select + R1`
     - `Load State/Load from Selected Slot`: `Select + L1`
     - `Other State Hotkeys/Increase Selected State Slot`: `Start + R1`
     - `Other State Hotkeys/Decrease Selected State Slot`: `Start + L1`
     - `Emulation Speed/Disable Emulation Speed Limit` (Fast Forward Hold): `Start + R2`
     - `Emulation Speed/Increase Emulation Speed`: `Select + R2`
     - `Emulation Speed/Decrease Emulation Speed`: `Select + L2`
     - `General/Toggle Pause`: `Select + A`
     - `General/Exit`: `Select + Start`
     - `Internal Resolution/Increase IR`: `Start + D-Pad Up`
     - `Internal Resolution/Decrease IR`: `Start + D-Pad Down`
     - `Graphics Toggles/Toggle Aspect Ratio`: `Start + D-Pad Right`
     - *Wii-specific hotkeys (when Wii controller profiles are written):*
       Shake Wiimote (`L1`), Shake Nunchuk (`L2`), Tilt Wiimote
       (`L2 + Left Stick`), Attach/Detach Nunchuk & Previous Game Profile
       (`Select + Left Stick Down`), Next Game Profile
       (`Select + Left Stick Up`), Previous/Next Wii Profile
       (`Select + Left Stick Left` / `Right`).
  5. On `io.github.maddex712.wiids` with `device.isDualScreen`: enables its
     dual-screen display configuration (*verify keys on device*).

### 4. PPSSPP family (`PpssppConfigurator`)

- **Packages:** `org.ppsspp.ppsspp` (PPSSPP),
  `org.ppsspp.ppssppduo` (PPSSPP Duo)
- **What `applyConfig` does:**
  1. Grants `MANAGE_EXTERNAL_STORAGE` + persisted SAF tree URI for
     `<ROMs>/psp`.
  2. Writes `/data/data/<pkg>/files/memstick_dir.txt` (verified in
     `libppsspp_jni.so`) pointing PPSSPP's Memory Stick root to `<ROMs>/psp`
     (SAF tree URI or POSIX path, *verify format on device*) so
     `PSP/SAVEDATA/`, `PSP/PPSSPP_STATE/`, and `PSP/SYSTEM/` live directly
     inside `<ROMs>/psp/PSP/` alongside the PSP ROMs instead of private app
     storage.
  3. Writes `<ROMs>/psp/PSP/SYSTEM/ppsspp.ini`: sets `CurrentDirectory` to
     `<ROMs>/psp` and disables on-screen touch controls
     (`ShowTouchControls = False`).
  4. Writes `<ROMs>/psp/PSP/SYSTEM/controls.ini`: binds PSP D-pad, analog stick, Cross /
     Circle / Square / Triangle, L/R, Start/Select, plus EmuDeck's PPSSPP
     chorded hotkeys (`deviceId-keyCode:deviceId-keyCode`, *verify Android
     gamepad `deviceId` prefix on device*):
     - `Pause` (Quick Menu): `Select + D-Pad Down`
     - `Save State`: `Select + R1`
     - `Load State`: `Select + L1`
     - `Next Slot`: `Start + R1`
     - `Previous Slot`: `Start + L1`
     - `SpeedToggle` (Fast Forward): `Select + R2`
     - `Rewind`: `Select + L2` *(matching EmuDeck's actual `controls.ini`; the
       EmuDeck wiki table contains a typo listing `Select + R2` for both)*
     - `Screenshot`: `Select + B`
     - `Exit App` (Stop Emulation): `Select + Start`

### 5. melonDS family (`MelonDsConfigurator`)

- **Packages:** `me.magnum.melonds` (melonDS),
  `me.magnum.melondualds` (WatermelonDS)
- **What `applyConfig` does:**
  1. Grants persisted SAF tree URI for `<ROMs>/nds` and writes
     `me.magnum.melonds_preferences.xml` (verified on melonDS 2.0.1 & from
     disassembled `res/xml/pref_save_files.xml`):
     - **`<long name="last_version" value="<context.versionCode>" />`** —
       **required sentinel**: without `last_version`, melonDS's first-run
       migration (`0 -> 40`) wipes `rom_search_dirs` empty.
     - `rom_search_dirs` (`StringSet` containing `<ndsTreeUri>` — plural!).
     - `use_rom_dir = true` and `save_state_location = "save_dir"` (explicitly
       keeps `.sav` battery saves and save states right next to each `.nds` ROM
       in `<ROMs>/nds/` rather than `"internal_dir"`).
     - `soft_input_behaviour = "hide_system_buttons_when_controller_connected"`.
  2. If `BiosScanner` finds NDS `bios7.bin`, `bios9.bin`, and `firmware.bin`,
     sets `use_custom_bios = true` and `bios_dir` (`StringSet` containing the
     BIOS folder SAF URI); otherwise sets `use_custom_bios = false` (FreeBIOS).
  3. Writes built-in gamepad bindings to `/data/data/<pkg>/files/controller_config.json`,
     encoding EmuDeck's melonDS hotkeys wherever melonDS Android natively
     supports chorded controller bindings *(verify chord support in
     `controller_config.json` on device; never bind destructive single-button
     hotkeys over NDS gameplay buttons)*:
     - Save State: `Select + R1`
     - Load State: `Select + L1`
     - Fast Forward: `Select + R2`
     - Pause / Play: `Select + A`
     - Stop Emulation: `Select + Start`
     - Close / Open Lid: `Start + D-Pad Up`
     - Swap Screens: `Start + D-Pad Left` or `Select + Y`
     - Toggle FPS Limit: `Start + D-Pad Right`
  4. On `me.magnum.melondualds` / `device.isDualScreen`: sets dual-screen top +
     bottom display mapping for AYN Thor.

### 6. ARMSX2 (`Armsx2Configurator`)

- **Packages:** `com.armsx2`
- **What `applyConfig` does:**
  1. Grants `MANAGE_EXTERNAL_STORAGE` and persisted SAF tree URIs for
     `<ROMs>/ps2` (`romsDirs`) and `<ROMs>/ps2/saves` (`systemDir`).
  2. Writes ARMSX2's SharedPreferences (keys verified in disassembled staging
     APK `3.0.4` — `vn2.smali` / `nv.smali`): marks `setupComplete = true`,
     points `romsDirs` at `<ROMs>/ps2`, and points `systemDir` at
     `<ROMs>/ps2/saves` so `memcards/`, `sstates/`, and `PCSX2-Android.ini`
     live right alongside the PS2 ROMs instead of private app storage.
  3. If `BiosScanner` finds a PS2 BIOS (`SCPH-*.bin` / `ps2_*.bin`), points
     `biosDir` at `<ROMs>/bios` (or copies it into `<ROMs>/ps2/saves/bios/`)
     and selects it in config (silently skipped if absent).
  4. Writes DualShock 2 controller bindings for Port 1, hides on-screen touch
     controls, and writes EmuDeck's PCSX2 / ARMSX2 `[Hotkeys]` section in
     `<ROMs>/ps2/saves/PCSX2-Android.ini` *(verify Android pad device prefix &
     chord syntax on device)*:
     - `OpenPauseMenu` (Quick Menu): `Select + D-Pad Down`
     - `SaveStateToSlot`: `Select + R1`
     - `LoadStateFromSlot`: `Select + L1`
     - `NextSaveStateSlot`: `Start + R1`
     - `PreviousSaveStateSlot`: `Start + L1`
     - `ToggleTurbo` (Fast Forward): `Select + R2`
     - `ToggleSlowMotion`: `Select + L2`
     - `TogglePause` (Pause / Play): `Select + A`
     - `Screenshot`: `Select + B`
     - `ShutdownVM` (Stop Emulation): `Select + Start`
     - `IncreaseUpscaleMultiplier`: `Start + D-Pad Up`
     - `DecreaseUpscaleMultiplier`: `Start + D-Pad Down`
     - `ToggleSoftwareRendering`: `Start + D-Pad Left`
     - `CycleAspectRatio`: `Start + D-Pad Right`

### 7. Eden family (`EdenConfigurator`)

- **Packages:** `dev.eden.eden_emulator` (Eden),
  `dev.igawa6.edenduo` (Eden Duo),
  `dev.eden.eden_emulator.dualscreen.debug` (Eden DS)
- **What `applyConfig` does:**
  1. Grants `MANAGE_EXTERNAL_STORAGE` and persisted SAF tree URI for
     `<ROMs>/switch`, and writes onboarding completion + game directory keys.
  2. Attempts to redirect `nand_directory` and `sdmc_directory` (verified keys
     in `libyuzu-android.so`) in `config/config.ini` to
     `<ROMs>/switch/saves/nand` and `<ROMs>/switch/saves/sdmc` so Switch saves
     live alongside `<ROMs>/switch/` *(verify on device whether Eden Android
     honors external `nand_directory` or hardcodes
     `/sdcard/Android/data/<pkg>/files/nand/user/save/`)*.
  3. If `BiosScanner` finds `prod.keys` (and optional `title.keys`), copies
     them into Eden's `keys/` directory (silently skipped if absent).
  4. Writes Pro Controller / Handheld Mode bindings for the built-in gamepad,
     hides on-screen touch controls, and encodes EmuDeck's Yuzu / Switch
     hotkeys where natively supported by Eden Android *(verify supported
     Android hotkey keys on device)*:
     - Quick Menu: `Select + D-Pad Down`
     - Pause / Play: `Select + A`
     - Fast Forward: `Select + R2`
     - Stop Emulation: `Select + Start`
     - Docked Mode Toggle: `Start + D-Pad Up`
     - GPU Accuracy: `Start + D-Pad Down`
     - Filter: `Start + D-Pad Left`
  5. For `edenduo` / `dualscreen.debug` on `device.isDualScreen`: enables
     dual-screen output flags (*verify on device*).

### 8. Cemu family (`CemuConfigurator`)

- **Packages:** `info.cemu.cemu` (Cemu dual-screen),
  `info.cemu.cemu.watermelonu` (WatermelonU), `info.cemu.cemuplus` (Cemu Plus)
- **What `applyConfig` does:**
  1. Grants persisted SAF tree URIs for `<ROMs>/wiiu` (game path in
     `settings.xml`) and `<ROMs>/wiiu/saves` (`storageSettings.customRootUri`
     in Cemu's `AppSettings` JSON DataStore — verified in `StorageSettings.smali`
     & `CemuDataStorage.smali`, which natively auto-syncs `mlc01/usr/save` to
     the custom SAF root so Wii U saves live with the ROMs). Store the game
     path as the root document URI within the granted tree. With a custom
     root, write settings, controller profiles and keys to the app's
     `no_backup/cemu-saf-mirror`; startup imports saves, not configuration.
  2. If `BiosScanner` finds Wii U `keys.txt`, copies it into Cemu's data
     directory (silently skipped if absent).
  3. Writes Wii U GamePad controller profile bound to the built-in gamepad,
     sets `inputOverlaySettings.isOverlayEnabled = false`, and writes Cemu
     Android's native multi-key `hotkeySettings` (`HotkeyCombo(keys)`, verified
     from `HotkeyAction.smali` & `HotkeyCombo.smali`):
     - `TOGGLE_MENU` (Quick Menu): `Select + D-Pad Down`
     - `QUIT` (Stop Emulation): `Select + Start`
     *(Note: EmuDeck's desktop Cemu table also lists Toggle Screens
     `Start + D-Pad Left` / `Select + Y` and Swap Screens `Start + D-Pad Down`
     / `Select + X`; bind them if exposed on Cemu Plus or future Cemu Android
     builds.)*
  4. When `device.isDualScreen`: sets Cemu's `emulationSettings`
     (`isPadOnExternalDisplay = true`, `isPadVisible = true`) for separate TV +
     GamePad dual-screen output on AYN Thor.

### 9. Flycast Dual Screen (`FlycastConfigurator`)

- **Packages:** `com.flycast.emulator.dualscreen`
- **What `applyConfig` does:**
  1. Grants `MANAGE_EXTERNAL_STORAGE` + persisted SAF tree URIs for
     `<ROMs>/dreamcast` and `<ROMs>/dreamcast/saves`.
  2. Sets `home_directory` in `com.flycast.emulator.dualscreen_preferences.xml`
     (verified in `BaseGLActivity.smali`, `Emulator.smali`, `Config.smali`) to
     `<ROMs>/dreamcast/saves` (*verify POSIX vs SAF URI format on device*) so
     `emu.cfg` and `data/` (BIOS, VMU saves `vmu_save_*.bin`, savestates) live
     alongside the Dreamcast ROMs instead of private app storage, and writes
     `emu.cfg` (`Dreamcast.ContentPath` → `<ROMs>/dreamcast`).
  3. If `BiosScanner` finds `dc_boot.bin` / `dc_flash.bin`, copies them into
     Flycast's `data/` directory (silently skipped if absent).
  4. Configures built-in gamepad bindings, hides touch controls, and applies
     EmuDeck's Flycast controller hotkeys *(verify Android mapping file keys on
     device)*:
     - Quick Menu (Dreamcast): `Select` *(on arcade / NAOMI titles, `Select`
       maps to Insert Coin instead, matching EmuDeck)*
     - If Flycast Android exposes native chorded bindings for Save State, Load
       State, Fast Forward, or Exit, align them to the standard EmuDeck chords
       (`Select + R1`, `Select + L1`, `Select + R2`, `Select + Start`).

### Wave 2 follow-on candidates (same interface, post-v1)

Once Wave 1 is proven on device, additional rehosted emulators from the catalog
slot straight into `autoconfig/emulators/` with zero engine changes:

- `org.citra.emu` (Citra MMJ)
- `org.vita3kplus.emulator` (Vita3K+)
- `io.github.kyannon.gbads` (GBA DS) & `com.khumam.gbaduo` (GBADuo)
- `io.wip.pico8` (PICO-8 Native)
- `com.armsx3` (ARMSX3)
- `com.rfandango.haku_x` (hakuX), `xendroid.compose` (XenDroid),
  `com.pokedaisy.app` (PokeDaisy)

---

## Part 5 — Settings, install lifecycle & platform contract

### Settings screen (`SettingsPage`)

When `deviceInfo.hasRootPowers == true`, a small section appears in Settings
with **only two rows**:

1. **Configure apps after installing** — `TshopSwitch`, **ON by default**.
   - Description: *"Automatically set up ROM folders, controllers, and BIOS
     paths for supported emulators after a fresh install. Updates never change
     your settings."*
2. **ROMs folder** — shows the current POSIX path (or `"Not set"`).
   - Activating it opens the controller-native folder chooser.
   - If the newly selected folder has no recognized system subfolders, shows
     the optional *"You picked an empty ROMs folder — should tShop set up
     standard ROM folders for you?"* dialog.

When `deviceInfo.hasRootPowers == false` (non-root Android devices and Web
Demo), **both rows are completely hidden** so Settings stays clutter-free.

### First-use ROMs folder prompt

Because **"Configure apps after installing"** defaults to **ON** on rooted
devices, a user may tap **Install** on Azahar (or another configurable
emulator) before ever visiting Settings:

1. Before starting a fresh install (`!installedPackages.containsKey(pkg)`), if
   `hasRootPowers && autoConfigEnabled && romsRootPath == null` and
   `appServices.canAutoConfigure(pkg)` is `true`:
   - Present a single controller-friendly prompt: *"Pick your ROMs folder so
     tShop can auto-configure `<App Name>` after installing."* with
     **[Pick ROMs folder]** and **[Skip for now]**.
   - Picking a folder opens the controller-native folder chooser (and the
     empty-folder scaffolding dialog if empty), saves `romsRootPath`, and
     proceeds with install + auto-config.
   - Choosing **Skip for now** proceeds immediately with a normal unconfigured
     install.
2. During an **Update All** queue or any update of an already-installed app,
   this prompt never appears.

### Install lifecycle integration

In `InstallQueueNotifier` and `MainActivity`:

1. At enqueue time, `InstallQueueNotifier` records
   `isFreshInstall = !installedPackages.containsKey(packageName)`.
2. When `handleInstallApkFile` finishes `pm install` via `RootBridge` (or
   standard `PackageInstaller` completion on a Magisk-rooted device if fallback
   occurred):
   - If `isFreshInstall && autoConfigEnabled && romsRootPath != null`:
     - Android looks up a matching `EmulatorConfigurator` in
       `AutoConfigRegistry`.
     - If matched, runs `applyConfig(context)` directly on the IO executor
       **before** emitting the `"succeeded"` install event (no extra
       `"Configuring…"` UI stage).
     - Any exception is caught and logged to `Talker`; `"succeeded"` is still
       emitted so the install is never marked failed.
   - For `RetroArchConfigurator`, the local config write finishes synchronously
     before `"succeeded"`, while `RetroArchCoreFetcher` downloads the starter
     core pack in an application-scoped background coroutine (bounded timeout,
     silent skip on network failure, writes into `cores/` via `RootFs`).
3. If `isFreshInstall == false` (an update), `AutoConfigRegistry` is **not
   invoked**.

### Platform channel contract (`dev.anais.tshop/app_services`)

| Method | Direction / args | Return |
| --- | --- | --- |
| `deviceInfo` *(extended)* | — | Adds `hasRootPowers: bool` and `rootBackend: "pservice" \| "su" \| "none"` |
| `canAutoConfigure` | `{ packageName: String }` | `bool` — whether any registered configurator's `postConfigCanApply` matches |
| `detectStorageVolumes` | — | List of mounted volumes `{ volumeId, label, rootPath, isRemovable, suggestedRomPaths }` |
| `listDirectory` | `{ path: String }` | Sorted subdirectories `{ name, path, hasRecognizedRomSubfolders }` |
| `createDirectory` | `{ parentPath: String, name: String }` | Created folder path |
| `scaffoldRomsFolder` | `{ romsRootPath: String }` | Creates ES-DE folder tree + `bios/`; returns count created |
| `installApkFile` *(extended)* | Adds optional `autoConfig: { enabled: bool, isFreshInstall: bool, romsRootPath: String?, romsVolumeId: String? }` | Runs `AutoConfigRegistry` seamlessly after fresh `pm install` |

On Flutter Web / desktop (`StubAppServices`), `hasRootPowers` is `false`,
`rootBackend` is `"none"`, `canAutoConfigure` returns `false`, and all storage
methods return empty results.

---

## Part 6 — Seam for Turnip drivers (next feature)

Downloading and installing recommended Adreno Turnip GPU drivers (from K11MCH1
/ Mr. Purple releases) into Snapdragon emulators (**Azahar**, **Eden**,
**Dolphin**, **Cemu**, **Vita3K+**) is the immediate follow-up feature layered
directly on top of this spec.

To ensure zero rework when adding it:

1. `DeviceProfile` already carries SoC/GPU identification fields (`socModel`,
   `gpuVendor`, `gpuRenderer`) so a future `TurnipDriverResolver` can match
   Adreno 6xx / 7xx / 8xx GPUs cleanly.
2. `PostConfigContext` is a structured data class — adding an optional
   `drivers: TurnipDriverProvider?` field later requires no changes to
   `EmulatorConfigurator`'s two-method signature (`postConfigCanApply` /
   `applyConfig`).
3. Emulators that support custom Vulkan drivers (Azahar, Eden, Dolphin, Cemu,
   Vita3K+) simply gain an extra helper call inside their existing
   `applyConfig` class once the driver feature lands.

---

## Part 7 — Prototype this first

> **Tip — Disassemble staging APKs first:** `staging.tshop.dev` already rehosts
> the exact APKs for every Wave 1 (and Wave 2) emulator
> (`/pointer.json` → `/catalog/catalog-<sha>.json` → `/apk/<sha>.apk`). Before
> guessing any preference XML key, DataStore JSON schema, or native INI key,
> pull the APK from staging and inspect it with `apktool d` + `strings` on
> `lib/arm64-v8a/*.so`. This already confirmed exact save-location and hotkey
> keys across Azahar (`hotkey_*`), melonDS (`use_rom_dir`,
> `save_state_location`), Cemu (`StorageSettings.customRootUri`,
> `HotkeyAction`, `EmulationSettings`), PPSSPP (`memstick_dir.txt`), ARMSX2
> (`systemDir`, `PCSX2-Android.ini`), Dolphin (`GCIFolderAPath`,
> `NANDRootPath`), Eden (`nand_directory`), and Flycast (`home_directory`).

Following [98-prototype-this-first.md](98-prototype-this-first.md), four
empirical questions are load-bearing and **must** be verified on a real AYN
Thor (Android 13, `PServiceBridge`) and a Magisk-rooted Android 14/15 device
(`su`) before writing all Wave 1 configurators:

| # | Prototype | What could go wrong | Pass criterion | Status (AYN Thor, Android 13 / API 33, 2026-12-20) |
| --- | --- | --- | --- | --- |
| 1 | **`SafGrantTool` via `app_process`** | Hidden `IUriGrantsManager` / `ExternalStorageProvider` binder signatures differ across Android 13/14/15, or grants work in memory but disappear on reboot | Azahar opens fresh with zero folder-picker dialogs, lists 3DS ROMs from both internal storage (`primary:`) and microSD (`<UUID>:`), and still lists them after a full reboot | **PASS on Thor** (spec updated to 2-step `documentsui` UID → `SafRelayService` → `takePersistableUriPermission` relay). Both `primary:` and microSD `6664-3431:` grants verified live in `dumpsys activity permissions`, flushed to `/data/system/urigrants.xml`, and scanned by fresh Azahar with zero dialogs. *Remaining:* verify on Magisk Android 14/15 and optional full-reboot check. |
| 2 | **Pre-first-launch `/data/data/<pkg>` seeding** | An emulator detects a missing sentinel file/pref on first launch and overwrites our freshly written `config.ini` or `SharedPreferences` | Azahar, Dolphin, RetroArch, and melonDS each preserve 100% of tShop-written settings across their very first launch and subsequent restart | **PASS on Thor** across all 4 emulators. Caught critical **melonDS 2.0.1** sentinel: omitting `<long name="last_version" value="<versionCode>" />` caused first-run migration to wipe `rom_search_dirs`; seeding `last_version` fixed it and scanned all NDS ROMs on launch #1. Also verified `/sdcard/Android/data/<pkg>` requires `<uid>:ext_data_rw` (`2770`/`0660`). |
| 3 | **AYN Thor controller mode capture** | Exact config syntax & trigger axes differ between Thor Odin Style (`0x0111`, `GAS`/`BRAKE`) and Xbox Style (`0x0112`, `LTRIGGER`/`RTRIGGER`) | Captured golden configs for Azahar, Dolphin, and RetroArch work in both Thor Quick Setting modes with zero manual remapping | **PASS on Thor.** Captured live `dumpsys input` in both `flip_button_layout=0` (`"Odin Controller"`, `0x2020:0x0111`, `BRAKE`/`GAS` only) and `1` (`"Xbox Wireless Controller"`, `0x2020:0x0112`, `LTRIGGER`/`RTRIGGER` mirrored to `BRAKE`/`GAS`, both `ControllerNum=1`). Corrected Azahar (`engine:gamepad`, integer `direction:1/-1`, `SecondaryDisplayLayout.BOTTOM_SCREEN=2`), Dolphin (`Android/<controllerNumber>/<name>`, `Axis 17+|Axis 23+` & `Axis 18+|Axis 22+`), and RetroArch (`AYN_Thor_Xbox.cfg` fixes bundled `Odin Controller (Xbox).cfg` name mismatch). |
| 4 | **RetroArch `arm64-v8a` core injection** | Placing buildbot `.so` files directly into `/data/data/com.retroarch.aarch64/cores/` hits SELinux `execmod`/context denials or ABI mismatch | Freshly installed RetroArch boots a game on at least 3 injected cores (e.g. `snes9x`, `mgba`, `mupen64plus_next`) immediately on first launch | **PASS on Thor (4/4 cores).** Fresh buildbot `arm64-v8a` `.so` + `info.zip` injected before first launch booted *ActRaiser* (`snes9x`), *Advance Wars 2* (`mgba`), *Zelda: Oracle of Ages* (`gambatte`), and *Kirby Super Star Ultra* (`melondsds`) with zero `dlopen` or SELinux errors. |

---

## Part 8 — Security, privacy & test plan

### Security invariants

- **No catalog-driven root actions:** The catalog schema (`catalog_models.dart`,
  `shared/src/types.ts`) does **not** gain any post-install script or config
  recipe fields. Everything executed as root is compiled Kotlin reviewed in
  GitHub PRs.
- **Strict path & argument hygiene:** Every package name is validated against
  Android's package-name regex; every filesystem path rejects NUL/newlines and
  is single-quoted (`shellSingleQuote`) before entering a `RootBridge` script.
  Configurators only write inside `/data/data/<targetPkg>/`,
  `/sdcard/Android/data/<targetPkg>/`, and the user-chosen `romsRootPath`.
- **Never touch `/system` or `/vendor`:** All operations are strictly user-data
  and standard Android permission/URI-grant APIs.

### Automated tests

1. **Android JVM unit tests (`client/android/app/src/test/kotlin/dev/anais/tshop/autoconfig/`):**
   - `AutoConfigRegistryTest`: enforces disjoint `postConfigCanApply` matching
     across all registered configurators (no two classes claim the same
     package).
   - `RomLayoutResolverTest`: verifies ES-DE canonical scaffolding,
     case-insensitive alias resolution (`3DS` vs `n3ds`, `PS1` vs `psx`), and
     SAF URI encoding for both `primary` and microSD `<UUID>` volumes
     (including spaces in folder names).
   - `BiosScannerTest`: verifies case-insensitive filename matching, sibling
     `BIOS/` fallback, and silent skip when BIOS files are absent.
   - `RootFsTest`: verifies generated batched shell scripts (`mkdir`, `cp`,
     `chown`, `chmod`, `restorecon`), single-quoting with spaces/apostrophes,
     and temp-file cleanup.
   - Per-emulator unit tests (`AzaharConfiguratorTest`,
     `RetroArchConfiguratorTest`, `DolphinConfiguratorTest`, etc.) using fake
     `RootFs` & `SafGranter` doubles asserting exact generated INI/XML/cfg
     contents (including co-located savegame paths and EmuDeck hotkey bindings
     in RetroArch `retroarch.cfg` / Thor autoconfigs, Azahar `config.ini`,
     Dolphin `Dolphin.ini` & `Hotkeys.ini`, PPSSPP `memstick_dir.txt` &
     `controls.ini`, melonDS preferences, Cemu `AppSettings`, ARMSX2
     `PCSX2-Android.ini`, and Flycast preferences) for:
     - AYN Thor in Odin Style (`0x0111`, dual-screen)
     - AYN Thor in Xbox Style (`0x0112`, dual-screen)
     - Generic single-screen rooted handheld
     - Missing vs present BIOS files
     - Pre-existing save files present in default app/shared save paths
       (asserts save-location redirection is skipped so existing saves are
       never orphaned)
2. **Flutter widget & unit tests (`client/test/`):**
   - `settings_page_test.dart`: verifies the two auto-config rows appear when
     `hasRootPowers == true` and are completely hidden when
     `hasRootPowers == false` (including Web Demo).
   - `install_queue_provider_test.dart`: verifies `isFreshInstall == true`
     passes auto-config enabled, `isFreshInstall == false` (updates) never
     triggers auto-config, first-use prompt triggers only when `romsRootPath`
     is null and `canAutoConfigure` is true, and auto-config failure never
     marks an install failed.

### On-device verification checklist (AYN Thor via `adb`)

1. Fresh tShop install on AYN Thor (`hasRootPowers == true`,
   `rootBackend == "pservice"`): Settings shows **Configure apps after
   installing** (ON) and **ROMs folder** (Not set).
2. Tap **Install** on **Azahar** before setting a ROMs folder → first-use
   folder chooser appears → create/select an empty folder on microSD →
   *"Empty ROMs folder"* dialog appears → choose **Set up folders** → ES-DE
   folders + `bios/` created → Azahar installs → open Azahar: zero setup
   wizard, zero folder picker, 3DS games listed, saves written under
   `<ROMs>/n3ds/saves/`, touch controls hidden, built-in pad & EmuDeck hotkeys
   mapped, dual-screen configured.
3. Place a PS2 BIOS in `<ROMs>/bios/` and install **ARMSX2** → opens with PS2
   games + BIOS already wired. Remove `prod.keys` and install **Eden** →
   installs and configures silently with no missing-BIOS warning.
4. Install **RetroArch (AArch64)** → opens straight into `ozone` with touch
   overlay off, ROMs & `bios/` wired, confirm/back matching Thor's active
   Controller Style, starter cores installed in `cores/`, saves/states written
   directly alongside ROM files (`savefiles_in_content_dir` /
   `savestates_in_content_dir`), and EmuDeck hotkeys (`Select + R1`/`L1`
   save/load state, `Select + D-Pad Left`/`Right` slot select, `Select + R2`
   fast-forward, `Select + D-Pad Down` Quick Menu, `Select + Start` exit)
   working in both Thor Odin and Xbox modes.
5. Push a simulated update to an already-installed emulator → verify user edits
   inside the emulator's config file remain 100% untouched after updating.
