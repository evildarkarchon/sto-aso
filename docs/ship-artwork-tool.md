# Ship Artwork maintenance

`ship-artwork-tool` is a strictly headless Java 25 utility (zero JavaFX toolkit
initialization) for inspecting, migrating, verifying, and cleaning up **Ship Artwork**
**Icon Cache** archives (`ship-artwork-v2.zip` and legacy `icons.zip`). Every
invocation must explicitly pass `--data-directory` naming the target data folder
(for example, your per-user `STO-ASO` data directory: `%LOCALAPPDATA%\STO-ASO` on
Windows, `~/Library/Application Support/STO-ASO` on macOS, or
`${XDG_DATA_HOME:-$HOME/.local/share}/sto-aso` on Linux). For legacy `icons.zip`
inspection or migration, that directory must also contain the five **GameData**
CSV files.

## Running from a packaged `STO-ASO` bundle

Portable `jpackage` bundles ship the native `ship-artwork-tool` launcher beside
the main `STO-ASO` executable (built via `.\gradlew.bat packageAppImage`):

- **Windows:** `STO-ASO\ship-artwork-tool.exe`
- **macOS:** `STO-ASO.app/Contents/MacOS/ship-artwork-tool`
- **Linux:** `STO-ASO/bin/ship-artwork-tool`

Using the bundled native launcher preserves exact process exit codes directly in
shells and automation scripts:

```powershell
& .\build\app-image\STO-ASO\ship-artwork-tool.exe inspect --data-directory "$env:LOCALAPPDATA\STO-ASO" --json
& .\build\app-image\STO-ASO\ship-artwork-tool.exe migrate --data-directory "$env:LOCALAPPDATA\STO-ASO" --json
& .\build\app-image\STO-ASO\ship-artwork-tool.exe verify --data-directory "$env:LOCALAPPDATA\STO-ASO" --json
& .\build\app-image\STO-ASO\ship-artwork-tool.exe cleanup --data-directory "$env:LOCALAPPDATA\STO-ASO" --confirm-legacy-cleanup --json
$LASTEXITCODE
```

## Running through Gradle

Developers can also run the same headless tool directly from the repository with
an installed JDK 25:

```powershell
.\gradlew.bat shipArtworkTool --args='inspect --data-directory C:\path\to\data'
.\gradlew.bat shipArtworkTool --args='migrate --data-directory C:\path\to\data --json'
.\gradlew.bat shipArtworkTool --args='migrate --data-directory C:\path\to\data --online-refresh'
.\gradlew.bat shipArtworkTool --args='verify --data-directory C:\path\to\data'
.\gradlew.bat shipArtworkTool --args='cleanup --data-directory C:\path\to\data --confirm-legacy-cleanup'
```

## Operations and exit codes

`inspect` inventories `icons.zip` and `ship-artwork-v2.zip` without changing
either archive. `migrate` admits recognizable legacy pixels as stale artwork in
the separate v2 archive and leaves `icons.zip` untouched. It is offline by
default and fails if any code attempts remote acquisition. `--online-refresh`
is valid only with `migrate`: it forces GitHub acquisition for canonical **Ship**
images that are not bundled, waits for all requested images to finish, and
reports requested, succeeded and failed source counts. Validation and composition
use the same headless **Ship Artwork** core as the application. A failed source
is a finding; existing valid artwork remains available.

`verify` reads and validates every v2 archive entry, including the manifest,
recipe, identities, digests, PNGs and source metadata. `cleanup` requires both a
successfully verified v2 archive in that invocation and
`--confirm-legacy-cleanup`. It deletes only the direct, regular `icons.zip` in
the resolved data directory. Missing, invalid or linked archive paths prevent
deletion. The cleanup status and target appear in both human and JSON reports.
`--json` is available for every operation.

The bundled launcher and Java process return `0` for a clean result, `2` for
invalid arguments, `3` for findings such as unmatched legacy entries or a refused
cleanup, and `4` for operational failures. Gradle reports the Java process exit
value when a nonzero status fails `shipArtworkTool`, while the Gradle wrapper
returns its own build-failure status. The JSON report includes `exitCode` in
either launch mode. Automated tests use scripted responses; they are not evidence
of a live GitHub refresh.
