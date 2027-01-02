# Star Trek Online Admiralty System Optimizer

**[Downloads and release notes can be found here](https://intrinsical.github.io/categories/sto-aso)**

ASO is a cross-platform **Java 25 LTS + OpenJFX 27** desktop application styled with **Windows 11 Fluent** Light, Dark, and System themes (AtlantaFX 3.0.0) and distributed as self-contained `jpackage` portable `app-image` archives (`STO-ASO`) that bundle their own minimal Java + JavaFX runtime.

## Data file location

ASO keeps **GameData** (`ships.csv`, `renamed.csv`, `traits.csv`, `events.csv`, `assignments.csv`, `hashes.md5`), `admirals.xml`, **Icon Cache** (`ship-artwork-v2.zip`), and UI preferences (`preferences.properties`) together in one writable data directory ([ADR-0006](docs/adr/0006-jpackage-data-directory-and-seeding.md)):

1. **Explicit override (all OSes and launch modes):** JVM property `-Daso.data.dir=<path>`, then environment variable `ASO_DATA_DIR`.
2. **Packaged `STO-ASO` portable `app-image` bundles (`jpackage`):**
   - **Default (recommended, preserves data across folder-replacement upgrades):**
     - **Windows:** `%LOCALAPPDATA%\STO-ASO`
     - **macOS:** `~/Library/Application Support/STO-ASO`
     - **Linux:** `${XDG_DATA_HOME:-$HOME/.local/share}/sto-aso`
   - **Opt-in portable mode (Windows and Linux only; never inside macOS `.app/Contents/`):** create an empty `portable.marker` file beside the `STO-ASO` folder root (`$ROOTDIR/portable.marker`) to store data in `$ROOTDIR/data`, or place `ships.csv` directly in `$ROOTDIR` for drop-in legacy beside-executable compatibility.
   - On first launch into an empty data directory, ASO atomically seeds initial **GameData** from the bundle's read-only `$APPDIR/data` directory and records `.bundled-seed.md5` so future upgrades refresh cleanly without overwriting local CSVs.
   - You can open your active data directory directly from inside the app via **About (`F1`) → Open Data Folder**.
3. **Developer / thin-JAR launches (`.\gradlew.bat run`, IDE, or non-`jpackage` JAR):** uses the directory beside the running JAR/classes if it contains `ships.csv`, otherwise the working directory or its `data/` subdirectory.

## Migrating from ASO v1.x

ASO 2.0 preserves full compatibility with v1.x `admirals.xml` files and `ship-artwork-v2.zip` **Icon Cache** archives:

1. Extract the new `STO-ASO-<version>-<os>-<arch>.zip` / `.tar.gz` archive to a clean folder and launch **STO-ASO** once so it initializes and seeds your OS per-user data folder.
2. Open **About (`F1`) → Open Data Folder**, then close **STO-ASO**.
3. Copy your v1.x `admirals.xml` (and optionally your existing `ship-artwork-v2.zip`) into that per-user data folder, replacing the newly created empty `admirals.xml`.
4. Re-launch **STO-ASO**. Your **Admirals**, **Rosters**, **Ship Usage**, and **Icon Cache** load directly without rebuilding artwork.

*Alternative portable or custom-folder options:* set `ASO_DATA_DIR` to your existing v1.x folder, or on Windows/Linux extract the portable bundle alongside your existing `ships.csv` / `admirals.xml` (or create `portable.marker` and copy your files into `$ROOTDIR/data`). If you still have a legacy v1.x `icons.zip`, migrate it offline using the bundled `ship-artwork-tool` CLI (see [docs/ship-artwork-tool.md](docs/ship-artwork-tool.md)).

## Building, Running, and Packaging

ASO requires an installed **JDK 25 LTS** ([ADR-0005](docs/adr/0005-hybrid-jpms-and-java-desktop-boundary.md), [ADR-0007](docs/adr/0007-gradle-9-openjfx-27-jpackage-build.md)). The committed Gradle 9.7.1 Wrapper supplies the verified Gradle version. Run the complete Tier-1 build and test suite from PowerShell with:

```powershell
.\gradlew.bat clean build
```

Common Gradle development, testing, and verification tasks:

```powershell
# Run the complete JUnit 5 suite (pure-JVM + OpenJFX 27 Headless Glass @FxTest)
.\gradlew.bat test
.\gradlew.bat test --tests "com.kor.admiralty.io.GameDataTest"
.\gradlew.bat test --tests "com.kor.admiralty.BuildHarnessTest.testsRunHeadlessly"

# Launch the JavaFX desktop app directly from Gradle
.\gradlew.bat run

# Build the non-shaded application JAR (build/libs/)
.\gradlew.bat jar

# Capture Light & Dark 1280x800 Headless Glass visual baselines (build/ui-visual-baselines/)
.\gradlew.bat captureUiVisualBaselines
.\gradlew.bat captureUiVisualBaselines --args="--compare C:\path\to\reference-baselines"

# Opt-in non-headless native OS Glass smoke check & interactive walkthrough
.\gradlew.bat nativeUiSmoke --args="--smoke"
.\gradlew.bat nativeUiSmoke --args="--interactive"

# Build & verify self-contained jlink/jpackage portable app-image archive
.\gradlew.bat packageAppImage packagePortableArchive verifyAppImage

# Headless GameData, Ship Filter, and Ship Artwork maintenance CLIs
.\gradlew.bat validateGameData --args="--icons-directory icons"
.\gradlew.bat shipFilterDiagnostic
.\gradlew.bat shipArtworkTool --args='inspect --data-directory C:\path\to\data'
```

`packageAppImage` downloads and SHA-256-verifies host Gluon OpenJFX 27 JMODs automatically (or uses an offline directory supplied via `-Pjavafx.jmods.dir=<dir>` or `PATH_TO_FX_MODS`). `jpackage` builds natively for the host OS/architecture.

## Help : Add or fix admiralty ship stats

Star Trek Online is constantly adding new ships to the game, and I don't have access to every ship in the game. I depend on you, the STO community, to provide me with information on the newest ships.

Specifically, information is currently required for the following ships:

 * Vaadwaur Juggernaut [T6]
 * Mirror Engle Escort Carrier [T6]
 * Styx Terran Dreadnought Cruiser [T6]
 * T'Pau Vulcan Scout Ship [T6]
 * Shran Light Pilot Escort [T6]
 * Gagarin Miracle Worker Battlecruiser [T6]
 * Fleet Shran Light Pilot Escort [T6]
 * Fleet Gagarin Miracle Worker Battlecruiser [T6]
 * M'Chla Pilot Bird of Prey [T6]
 * Qugh Miracle Worker Battlecruiser [T6]
 * Fleet M'Chla Pilot Bird of Prey [T6]
 * Fleet Qugh Miracle Worker Battlecruiser [T6]

**<span style="font-size:larger;">[Click here to submit admiralty ship information](https://github.com/intrinsical/sto-aso/issues/new?template=submit-admiralty-ship-information.md&labels=ship+info&title=New+admiralty+ship)</span>**

## Help : Add support for tracking ship maintenance

Currently when a ship is "Deployed" on an Admiralty assignment, the ship is removed from the [Admiral's](src/com/kor/admiralty/beans/Admiral.java) list of Active Ships and put into the list of Maintenance Ships. The user has to manually move ships out of Maintenance and back into Active.

It would be nice if ASO could track when each ship is ready to be deployed again and automatically move the ship out of Maintenance at the right time.

TODOs:
 * When the program starts, move ships that are ready to be deployed out of Maintenance.
 * While the program is running, have a background timer move ships that are ready to be deployed out of Maintenance.
 * Update the UI to display remaining maintenance times across [Ship.java](src/com/kor/admiralty/beans/Ship.java), [ShipCardCells.java](src/com/kor/admiralty/ui/cards/ShipCardCells.java), and [AdmiralWorkspace.java](src/com/kor/admiralty/ui/workspace/AdmiralWorkspace.java).
