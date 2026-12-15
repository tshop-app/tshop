# Contributing to tShop

Thanks for wanting to help out! Contributions are welcome under the [AGPL-3.0](COPYING) license and our [Code of Conduct](code_of_conduct.md).

### What you need

- **[Bun](https://bun.sh)** (`1.4.5`+) — runs the server, shared package, CLI, and workspace scripts.
- **[FVM](https://fvm.app)** — manages the pinned Flutter SDK (`client/.fvmrc`). Always use `./flutterw` and `./dartw` in `client/`, never a global `flutter`.
- **[Tailscale](https://tailscale.com)** — recommended for any Android dev, both on real handhelds and in the Android emulator. `./flutterw` automatically picks up your machine's Tailscale hostname/IP and points debug Android builds at `http://<your-host>:8787` (falling back to your LAN IP if Tailscale isn't running), which also avoids special-case emulator networking — Tailscale works even from inside the emulator as long as the host has it installed (at least on Linux). On a physical handheld, run Tailscale on both your dev machine and the handheld.
- **JDK 21 & Android SDK** — needed to build/run on Android (via Android Studio or the Android command-line tools with `platform-tools` / `adb`; add `build-tools` 30+ if you're also using the `tshop` CLI's APK tools). Skip this if you're only working on the server or web target.
- **Chrome / Chromium** — if you want to run the web demo (`./flutterw run -d chrome`).

### Repo layout

- `client/` — Flutter app for Android handhelds, plus a browser demo target (web stubs out device installs).
- `server/` — Cloudflare Worker (Void + local Wrangler D1/R2).
- `shared/` — shared catalog schema, Ed25519 signing, compiler, and admin API client.
- `cli/` — `tshop` CLI and local admin console (`bun run admin`).
- `design/` — Storybook UI playground (`bun run storybook`).

### Setting up the server

From the repo root:

```bash
bun install
bun run --cwd server seed
bun run dev
```

`seed` pulls a few apps from each category off `staging.tshop.dev` (cached in `server/.seed-cache/`), runs local D1 migrations, populates local D1/R2, and signs a local `pointer.json`. Pass `-- --no-apks` for a fast metadata/art-only seed, or `-- --help` for more options.

`bun run dev` starts the local Worker on `http://0.0.0.0:8787`.

### Running the client

In another terminal:

```bash
cd client
fvm install
./flutterw run              # Android device (installs side-by-side as "tShop Dev")
./flutterw run -d chrome    # web demo (points at http://127.0.0.1:8787)
./flutterw run -d linux     # Linux desktop demo
```

A few notes:

- Debug Android builds use package ID `dev.anais.tshop.dev` ("tShop Dev"), so they won't clobber a staging or release install.
- Make sure USB or wireless debugging is enabled on your handheld, and grant "Install unknown apps" to tShop Dev if you're testing APK installs.
- To point at a different server URL, pass `--dart-define=TSHOP_CATALOG_BASE_URL=http://...`.

### Running checks and tests

For the TypeScript workspace (`shared`, `server`, `cli`) from the repo root:

```bash
bun run --cwd server prepare:void  # only needed if you haven't run seed/dev yet
bun run check                      # format + lint (`bun run fmt` fixes formatting)
bun run typecheck
bun run test
```

For the Flutter client from `client/`:

```bash
./tool/verify                      # format check, analyze, test, and web build
```

### Opening a PR

- Keep PRs focused and make sure the checks above pass. Tell your agent to really emphasize making PRs **reviewable**, I cannot sanely review or accept your giant-ass 3000+ line PR. 
- Write plain-English commit messages and branch names — please don't use semantic prefixes like `feat:`, `fix:`, or `chore:`.
