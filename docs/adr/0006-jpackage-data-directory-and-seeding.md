---
status: accepted
---

# Resolve writable application data in an OS per-user directory for jpackage bundles, with bundled seed GameData and opt-in portable mode

To ship ASO as cross-platform `jpackage` `app-image` bundles while keeping `admirals.xml`, **GameData Refresh**, **Icon Cache** (`ship-artwork-v2.zip`), and UI preferences writable under read-only extraction locations (`Program Files`, `/opt`), signed macOS `.app` bundles, and folder-replacement upgrades, `AppBootstrap` resolves one single writable data directory per launch with explicit override, `jpackage` per-user default (with Windows/Linux portable opt-in), and non-`jpackage` legacy/development fallback.

Resolution precedence (owned solely by `AppBootstrap`, preserving `AppSession.dataDirectory()` and `ShipArtworkTool --data-directory` as one directory):

1. **Explicit override (all OSes and launch modes):** `-Daso.data.dir=<path>` JVM system property, then a non-blank `ASO_DATA_DIR` environment variable.
2. **`jpackage` bundle (`jpackage.app-path` present, with `-Daso.bundled.data.dir=$APPDIR/data` and `-Daso.app.root=$ROOTDIR` injected via `--java-options`):**
   - **Windows and Linux opt-in portable mode** (never inside macOS `.app/Contents/`): if `$ROOTDIR/portable.marker` exists, use `$ROOTDIR/data`; otherwise, if `$ROOTDIR/ships.csv` exists, use `$ROOTDIR` directly for drop-in beside-executable backward compatibility.
   - **Default (all three OSes, and always on macOS `.app`):** OS-standard per-user data directory — `%LOCALAPPDATA%\STO-ASO` on Windows, `~/Library/Application Support/STO-ASO` on macOS, and `${XDG_DATA_HOME:-$HOME/.local/share}/sto-aso` on Linux.
3. **Non-`jpackage` launches (legacy thin JAR, exploded IDE, or Gradle development runs):** Unchanged ADR-0001 order — directory containing the running JAR/classes if it contains `ships.csv`, otherwise the current working directory if it contains `ships.csv`, otherwise `data/` beneath the working directory if it contains `ships.csv`, otherwise the working directory.

Read-only seed **GameData** (`*.csv` and `hashes.md5`) is bundled inside `jpackage --input` at `$APPDIR/data` uniformly across Windows, macOS, and Linux. When `AppBootstrap.openSession()` or `openSessionWithoutRefresh()` targets a directory lacking `ships.csv` (per-user directory, `portable.marker`, or an empty explicit override) and `$APPDIR/data` is present, `AppBootstrap` creates the directory if needed, seeds it atomically (copying the four non-marker CSVs and `hashes.md5` first, then `ships.csv` last so partial failures retry cleanly on the next launch), and records `.bundled-seed.md5` containing the acknowledged bundled manifest. On subsequent launches, upgrades never overwrite existing user CSVs from `$APPDIR/data`; instead, if `$APPDIR/data/hashes.md5` differs from `.bundled-seed.md5` and the user's live `hashes.md5` does not already match bundled `hashes.md5`, **GameData Refresh** is treated as due once and `.bundled-seed.md5` updates once the refresh succeeds or matches, preserving the normal 7-day cadence after online refreshes without looping. `AppBootstrap.loadGameData()` remains strictly read-only and never writes or seeds disk.

## Considered Options

- **Retain ADR-0001 beside-executable resolution everywhere:** We did this for the thin-JAR Swing build and supersede it for JavaFX `jpackage` bundles because `$APPDIR` sits inside read-only install locations (`Program Files`, `/opt`), writing into macOS `.app/Contents/` breaks code signing and Gatekeeper App Translocation, and replacing an extracted `app-image` folder during an upgrade would delete user `admirals.xml` and **Icon Cache** files.
- **Split OS-standard directories (separate config, data, and cache roots):** Separates UI preferences, `admirals.xml`/**GameData**, and **Icon Cache** (e.g., XDG `CONFIG`/`DATA`/`CACHE` or `%APPDATA%`/`%LOCALAPPDATA%`), but breaks ASO's single-directory `AppSession.dataDirectory()` and `ShipArtworkTool --data-directory` contract and complicates user backups and support.
- **Windows `%APPDATA%\STO-ASO` (Roaming) instead of `%LOCALAPPDATA%\STO-ASO`:** Avoided because roaming profiles replicate multi-megabyte **Icon Cache** archives (`ship-artwork-v2.zip`) unnecessarily while `%LOCALAPPDATA%` stays per-machine and standard for desktop app state.
- **Default Windows/Linux `app-image` to writable `$ROOTDIR/data`:** Risks accidental loss of `admirals.xml` whenever a user deletes and replaces the `STO-ASO` directory to upgrade; opt-in `portable.marker` and legacy `$ROOTDIR/ships.csv` give portable users explicit control.
- **Bundle seed GameData via `jpackage --app-content`:** Rejected because JDK 25 `--app-content` places files in platform-divergent destinations and drops files directly into macOS `Contents/` unless wrapped in `Resources/`, risking invalid macOS bundles.
- **Overwrite user CSVs from `$APPDIR/data` on upgrade using file timestamps:** Avoided because archive extraction or build timestamps can disagree with recent **GameData Refresh** writes and risk downgrading newer GitHub **GameData** or clobbering local edits; `.bundled-seed.md5` triggers at most one safe online refresh check instead.

## Consequences

- `AppBootstrap` remains the sole module knowing the data-directory and seeding rules, keeping OS/environment/property/bundled-seed test seams package-private while `AppSession.dataDirectory()`, `GameData`, `GameDataRefresh`, `AdmiralsStore`, `ShipArtwork`, and `ShipArtworkTool` continue accepting one `Path`.
- Future UI preferences (`themeMode`, clamped window bounds/maximized, `stayOnTop`) live in `AppSession.dataDirectory()` alongside — never inside — `admirals.xml`.
- Existing v1.x thin-JAR users migrate via release-notes and `README.md` copy instructions (plus seamless drop-in compatibility when extracting over a folder containing `ships.csv` or setting `ASO_DATA_DIR`), aided by a subtle **"Open Data Folder"** action in the `About` dialog rather than a first-run migration wizard.
- `docs/adr/0001-data-dir-beside-executable.md` remains marked superseded-for-JavaFX while Swing runs on `master` and is deleted once the Swing application is retired.
