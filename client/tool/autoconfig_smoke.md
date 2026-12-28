# Android auto-configuration smoke test (#151)

Use a disposable rooted Android device. This **replaces the debug app**, changes
its ROM settings and installs real packages. It does not uninstall anything.
Remove the target packages yourself for a fresh run; uninstalling deletes
private settings and may destroy saves. Use a separate test ROM tree.

From `client/`, with one device connected:

```sh
./flutterw build apk --debug --dart-define=TSHOP_CHANNEL=release -t tool/autoconfig_smoke.dart
adb install -r build/app/outputs/flutter-apk/app-debug.apk
adb shell mkdir -p /storage/emulated/0/Smoke151/nds
adb shell am force-stop dev.anais.tshop.dev
printf '%s\n' /storage/emulated/0/Smoke151 primary me.magnum.melonds me.magnum.melondualds |
  adb shell 'run-as dev.anais.tshop.dev sh -c "mkdir -p files; cat > files/smoke.txt"'
adb shell am start -n dev.anais.tshop.dev/dev.anais.tshop.MainActivity
adb logcat -T 100 MainActivity:I AutoConfigRegistry:V RootFs:V RetroArchCoreFetcher:V flutter:I '*:S' |
  grep -Ei 'Smoke:|auto-config|RootFs|RetroArchCoreFetcher'
```

The first two lines are the absolute ROM root and volume ID. For microSD use
`/storage/<UUID>/Smoke151` and the UUID from `adb shell sm list-volumes all`.
Append one exact package ID per line. Put homebrew in the corresponding
system folders before launching the emulators.

Grant root when prompted. The plain blue screen is intentional. The job is
consumed once on startup. It uses the normal signed catalog, install queue,
APK verification, fresh-install detection and platform auto-configurator,
not the storefront UI. Downloads use privacy mode. Wait for
`Smoke: batch finished` and check failed tasks; RetroArch cores run separately.

**An auto-configured log is not a pass.** Check versions with
`adb shell dumpsys package PACKAGE`, persisted read/write grants with
`adb shell dumpsys activity permissions` and actual files from outside
tShop's mount namespace (e.g. rooted adb under `/data/data/PACKAGE`).
Launch from the launcher before changing settings, check discovery, play,
save, reboot and reload. Record these separately. Avoid publishing raw
logcat: download URLs may contain temporary credentials.

For WatermelonU and Cemu Plus, put a Wii U homebrew bundle such as
`appstore.wuhb` in `wiiu/` before launch. Check the library in list view,
then Game paths and Controller 1's individual bindings after a restart.
With a custom storage root, Cemu reads settings and profiles from
`/data/data/PACKAGE/no_backup/cemu-saf-mirror`, not the shared save folder.

For PokeDaisy 1.7.2, use a known supported title from your own library.
Its scanner reads newline-separated filesystem paths from `roms_folders`,
but `RomFolder.Entry.getListed()` filters results by game classification.
Generic GBA/DS probes can be scanned and still not appear. Check the
`rom-folder-scan.tsv` index separately from the visible list.

Restore the regular debug entry point with `./flutterw build apk --debug`
and `adb install -r build/app/outputs/flutter-apk/app-debug.apk`.
