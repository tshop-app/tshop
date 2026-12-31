## Quick Questions

### Is tShop free? Are there ads or accounts?

Yes - tShop is free and open-source software (AGPL-3.0), with no ads or account required. The [source code is on GitHub](https://github.com/tshop-app/tshop).

### What data does tShop collect?

Aggregate download and install-failure counts, plus information you choose to send in crash reports, suggestions, or support messages. Our analytics do not explicitly save IP addresses or user-agent strings, but logs and diagnostic reports can contain them. See the [Privacy Policy](/privacy).

### Where are the ROMs / BIOS files / games?

tShop does _not_ host or distribute any copyrighted games, ROMs, BIOS files, or firmware - only software that can be legally and freely distributed, such as emulators, launchers, native ports, utilities, and free/open-source games. We also can't help with finding copyrighted game files.

### How is this different from Obtainium, F-Droid, or the Play Store?

tShop is a store designed specifically for Android handhelds - F-Droid and Play Store often don't have many emulators or recomps, and getting them into those stores is super difficult, so app devs simply don't do it. Obtainium is popular in this scene, but it relies on third-party JSON lists that often aren't comprehensive or don't include a lot of the really cool Recomps that we see nowadays.

### What devices does tShop support?

tShop is built originally for the AYN Thor but it should work on any relatively modern Android handheld - note that some handhelds such as the Anbernic RG35XX are based on Linux or other custom OS's and won't work with tShop. While phones, tablets, and even Android TVs should ostensibly work, our main target is gaming handhelds.

## Installing, Updating, & Troubleshooting

### Why does an app say "Installed from another source"?

Android requires every update to an app to be signed with the exact same cryptographic key as the copy already on your device. Copies from the Play Store, F-Droid, or preinstalled by your handheld's manufacturer are often signed with a different key than the official upstream APK that tShop distributes, so Android won't allow tShop to update over them.

To let tShop manage and update the app, you'll need to uninstall the existing copy first and then install it from tShop. **Back up your saves, configs, and controller mappings before uninstalling**, since Android deletes an app's private data when you remove it. (Note that some vendor-preinstalled system apps can't be uninstalled at all.)

### If I already installed an app from GitHub or Obtainium, will tShop detect it?

Yes! tShop checks your installed apps against the catalog. If the signing key matches the official upstream release, tShop automatically picks it up in your **Library** and offers updates for it - you don't need to reinstall anything.

### Why does Android ask me to confirm installs and updates (or why are they silent on some devices)?

On some Android devices, tShop uses Android's standard package installer. You'll be asked to enable "Install unknown apps" for tShop during onboarding, and Android will show a system confirmation prompt for first-time installs. On Android 12 and later, updates to apps that tShop installed can often apply without extra confirmation prompts.

On Retroid and AYN devices, tShop can install and update apps silently without confirmation dialogs. Shizuku and root are never required to use tShop.

### How do I update tShop itself?

tShop updates itself right inside the app. Whenever a new release is available, a tShop tile appears at the front of **Library → Updates available**, and it's included in **Update All** (where it runs last so your other updates finish before tShop restarts).

If your version of tShop ever becomes too old to read a newer catalog format, Library will let you know an update is required before newer catalogs can load.

### Why does an app say my version is newer than the catalog (and where are nightly builds)?

tShop tracks vetted stable releases rather than daily nightlies, and if a new upstream release fails our validation checks or looks broken, we keep serving the last known-good version instead of pushing a bad update to your handheld. If you've sideloaded a beta, nightly, or newer build yourself, tShop will leave it alone.

### What happens if an app is removed from tShop?

Nothing is ever uninstalled from your device. If an app is removed from the catalog, your installed copy keeps working normally - tShop just won't list it or deliver future updates for it.

### Why aren't GPU drivers (Turnip), mods, or `.xapk` bundles in tShop?

tShop distributes standard Android `.apk` apps only. Split-APK containers (`.xapk`, `.apks`), GPU driver zips, mods, and game-data packs aren't supported right now, though this is an area that tShop may improve on in the future for AYN and Retroid devices which allow tShop to reach into apps and configure them

### Why isn't a specific fork or emulator in the catalog?

Besides keeping the catalog curated and actively maintained (see the inclusion criteria below), one common technical limit is **package ID collisions**: Android identifies apps by their package ID (like `org.dolphinemu.dolphin`). If a fork reuses the same package ID as the upstream app, tShop can only carry one of them so they don't overwrite each other.

## ROM Folders & Frontends

### How do tShop's ROM folders work with ES-DE and Cocoon?

When tShop sets up an empty ROMs folder, it uses **ES-DE**'s standard lowercase folder names (`n3ds`, `ps2`, `snes`, `mame`, `fbneo`, `neogeo`, etc.), which work out of the box with ES-DE and most other Android frontends.

If you use **Cocoon**, there are two naming differences to keep in mind:

| System                       | ES-DE default        | Cocoon expects                                       | What to do in Cocoon                                                                                                                                                                        |
| ---------------------------- | -------------------- | ---------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Arcade                       | `arcade` (catch-all) | Per-emulator / board (`mame`, `fbneo`, `cps1`, etc.) | Put arcade ROMs in the specific emulator or board folder instead of `arcade`. tShop already creates `mame`, `fbneo`, and `neogeo`; create extra board folders like `cps1` if you need them. |
| PC Engine / TurboGrafx-16    | `pcengine`           | `tg16`                                               | Use `tg16` (see below).                                                                                                                                                                     |
| PC Engine CD / TurboGrafx-CD | `pcenginecd`         | `tg-cd`                                              | Use `tg-cd` (see below).                                                                                                                                                                    |

**Why both `pcengine`/`pcenginecd` and `tg16`/`tg-cd` exist:** Android internal shared storage (FUSE) and exFAT/FAT32 SD cards don't support symlinks, so tShop can't symlink one name to the other. Following EmuDeck and ES-DE's convention, tShop keeps `pcengine` and `pcenginecd` and also scaffolds and accepts `tg16` and `tg-cd` as separate folders so both Japanese and US/Cocoon setups work without manual renaming.

### Which RetroArch systems and cores does tShop set up automatically?

When RetroArch auto-configuration runs on a supported device, tShop downloads these `arm64-v8a` starter cores directly from the upstream libretro buildbot and configures matching playlists and baseline controller remaps for them (you can always download additional cores inside RetroArch's Online Updater):

| System                                             | Core                   | Core File                                    |
| -------------------------------------------------- | ---------------------- | -------------------------------------------- |
| 3DO                                                | Opera                  | `opera_libretro_android.so`                  |
| Arcade / Neo Geo                                   | FinalBurn Neo          | `fbneo_libretro_android.so`                  |
| Arcade (MAME)                                      | MAME 2003-Plus         | `mame2003_plus_libretro_android.so`          |
| Atari 2600                                         | Stella                 | `stella_libretro_android.so`                 |
| Commodore Amiga                                    | PUAE                   | `puae_libretro_android.so`                   |
| DOS                                                | DOSBox-Pure            | `dosbox_pure_libretro_android.so`            |
| Game Boy / Game Boy Color                          | Gambatte               | `gambatte_libretro_android.so`               |
| Game Boy Advance                                   | mGBA                   | `mgba_libretro_android.so`                   |
| NES / Famicom                                      | Nestopia               | `nestopia_libretro_android.so`               |
| Nintendo 64                                        | Mupen64Plus-Next GLES3 | `mupen64plus_next_gles3_libretro_android.so` |
| Nintendo DS                                        | melonDS DS             | `melondsds_libretro_android.so`              |
| PC Engine / TurboGrafx-16 & CD                     | Beetle PCE             | `mednafen_pce_libretro_android.so`           |
| PlayStation 1                                      | SwanStation            | `swanstation_libretro_android.so`            |
| ScummVM                                            | ScummVM                | `scummvm_libretro_android.so`                |
| Sega 32X                                           | PicoDrive              | `picodrive_libretro_android.so`              |
| Sega Dreamcast                                     | Flycast                | `flycast_libretro_android.so`                |
| Sega Master System / Game Gear / Genesis / Sega CD | Genesis Plus GX        | `genesis_plus_gx_libretro_android.so`        |
| Sega Saturn                                        | Beetle Saturn          | `mednafen_saturn_libretro_android.so`        |
| SNES / Super Famicom                               | Snes9x                 | `snes9x_libretro_android.so`                 |
| Virtual Boy                                        | Beetle VB              | `mednafen_vb_libretro_android.so`            |

## Apps

### Why do certain apps send me to GitHub rather than just installing?

Some authors have requested (either legally via license terms, or have asked in the README) that their app not be rehosted in binary form, such as DuckStation. To honor this request while still helping tShop users discover cool apps, we make a separate type of "landing page" listing that advertises an app, but doesn't install it for you - you'll have to go to the page to install it manually.

We don't track updates for apps like this, so unfortunately you'll have to keep an eye on these apps by-hand.

### What criteria does an app have to meet in order to be included in tShop?

There aren't many requirements in order to be included, but a few are important for legal reasons:

- **The app has to have a LICENSE file** (or similar) that indicates the app binaries can be shared. Some people and even authors believe that a GitHub repo without a license is "do whatever you want", but actually from a legal perspective it's the exact opposite - these repos are "All Rights Reserved" and technically, no one can do anything with it!
- **The app cannot be a patched version of commercial software**. GameHub Lite is a popular example of this, there is no license associated with this so we cannot redistribute it
- **The app's name cannot be the same as a popular commercial IP** - there's a reason it's called "Ship of Harkinian" and not "Ocarina Of Time Recomp". If you're an app author and want to fix this, the legally safe way to do this is to call it "SomeOtherName _for_ <Commercial IP>"

### I love this! How can I suggest a new app to add?

Use the [Suggest a new app](/suggest) page! Give us the app's name, URL, and what makes it cool. A reply email is optional.

### I'm the author of an app and I hate this! How can I get my app removed?

Regardless of an app's legal license permitting it, we will gladly honor the wishes of app authors who don't want their apps to be in tShop. We can also convert your app to a landing-page only, so that users visit your GitHub (or any other) page rather than install the app directly. Please contact `support@tshop.dev` and we will respond right away.

### Why is it called “tShop”

The name is a nod to the Nintendo 3DS homebrew store **hShop** (just like the grid UI is inspired by the 3DS home menu and eShop), and since it was originally built for the AYN **T**hor - **tShop**!
