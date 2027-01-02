# Research: JavaFX 25+ with Gradle 9, JPMS, `jlink`, and `jpackage` Cross-Platform Packaging

**Ticket:** Wayfinder #105 (under Map #103)  
**Repository:** `evildarkarchon/sto-aso`  
**Standing Constraints:** Java 25 LTS minimum; Gradle 9.7.1 Kotlin DSL; self-contained `jpackage` / `jlink` bundles on Windows, macOS, and Linux; open-source `GPL-3.0-or-later`-compatible dependencies only; preserve `admirals.xml`, **GameData**, **Icon Cache**, and headless CLIs (`ShipArtworkTool`, `GameDataValidator`, `ShipFilterDiagnostic`).

---

## Executive Summary

1. **Pin to OpenJFX 25 LTS (e.g., `25.0.5.1`+) from Gluon / Maven Central — not JavaFX 26 and not Oracle's JavaFX downloads.** JavaFX 26 (non-LTS, GA Mar 2026) reached end-of-updates with `26.0.2` in July 2026, whereas JavaFX 25 LTS (GA Sep 2025, min JDK 23) receives ongoing quarterly public security/stability updates (`25.0.5.1` released Nov 2026; quarterly CPUs planned through 2028+). OpenJFX binaries from Gluon and Maven Central (`org.openjfx:*`) are licensed under **GPLv2 + Classpath Exception (`GPLv2+CE`)**, which is compatible with ASO's `GPL-3.0-or-later`. By contrast, Oracle's JavaFX downloads use the proprietary NFTC/OTN license and fail the open-source constraint.
2. **Use standard open-source JDK 25 (e.g., Eclipse Temurin 25) + Gluon OpenJFX 25 JMODs for `jlink`/`jpackage`, and Maven Central `org.openjfx` JARs for dev/test.** Liberica Full JDK 25 and Azul Zulu 25 CA FX (both `GPLv2+CE`) are valid optional conveniences that bundle OpenJFX JMODs, not strict requirements. Linking from **JMODs** (rather than Maven Central modular JARs) places native libraries directly into the runtime image and avoids runtime extraction to `~/.openjfx/cache/`, which matters for macOS signing/notarization and locked-down desktops.
3. **Avoid `org.openjfx.javafxplugin` on Gradle 9.7.1; prefer a small Gradle `ComponentMetadataRule` + direct Gradle `Exec` tasks wrapping JDK 25 `jlink` and `jpackage`.** `org.openjfx.javafxplugin` has had no Plugin Portal release since `0.1.0` (Sep 2023), carries unreleased Configuration Cache fixes, emits Gradle 9 deprecation warnings (`#181`), and has open JDK 25/Gradle 9 test failures (`#182`). `org.beryx.jlink` (`4.2.0`) and `org.beryx.runtime` (`2.0.1`) added Gradle 9 support, but both still have open issues with JEP 493 JDKs such as Eclipse Temurin 25 that omit `$JAVA_HOME/jmods` (`#315`, `#161`). Direct `Exec` tasks using Gradle's `javaToolchains` are Configuration-Cache-safe, have zero third-party plugin risk, and give exact control over JDK 25's new flags (`--enable-native-access=javafx.graphics`, explicit `--add-modules` after JDK 25 dropped `--bind-services`, `--compress=zip-6`).
4. **Use the Hybrid JPMS model: a modular `jlink` runtime (JDK 25 + OpenJFX 25 JMODs) paired with ASO's non-modular application JAR and classpath dependencies in `jpackage --input`.** This puts `javafx.*` in the boot module layer as named explicit modules (eliminating `"Unsupported JavaFX configuration"` warnings, removing the need for a dummy launcher class, and satisfying JEP 472 with `--enable-native-access=javafx.graphics`), while preventing `jlink` from failing on ASO's non-modular dependencies (`commons-csv`, `txtmark`) and avoiding `jrt:/` `CodeSource` surprises. If ASO later adopts a full `module-info.java`, upgrading to Jakarta XML Binding 4.0.x (`4.0.6` API / `4.0.10` runtime) requires `opens com.kor.admiralty.io to jakarta.xml.bind;` and explicit service-provider module addition (`org.glassfish.jaxb.runtime`, `jdk.crypto.ec`) because JDK 25 `jpackage` no longer enables `--bind-services` by default.
5. **`java.desktop` cannot be excluded from a JavaFX 25 `jlink` runtime image.** Verified directly in `openjdk/jfx` (`jfx25` and `master`): both `javafx.base` and `javafx.graphics` declare mandatory `requires java.desktop;` (as does `org.glassfish.jaxb.runtime`). Eliminating `java.beans.PropertyChangeSupport` from `Admiral`/`Admirals` or `BufferedImage`/`ImageIO` from `ShipArtwork` will **not** remove `java.desktop` (~12–13 MiB in `jlink` images) from ASO's JavaFX runtime.
6. **Reopen ADR-0001 for installed `jpackage` bundles, while preserving ADR-0001 for portable `app-image` and thin-JAR launches.** In `jpackage` layouts, `AppBootstrap.candidateExecutableDirectory(...)` resolves to `<install>/app` (Windows), `<App>.app/Contents/app` (macOS), or `/opt/<app>/lib/app` (Linux) — or `jrt:/<module>` if linked into the runtime image — and system install roots (`Program Files`, `/Applications`, `/opt`) are read-only (and mutating `.app/Contents/` breaks macOS code signing). Installed bundles must keep read-only seed **GameData** in `$APPDIR/data` and write `admirals.xml`, **GameData Refresh** files, and the **Icon Cache** (`ship-artwork-v2.zip`) to OS-standard per-user data directories.
7. **Keep all three headless CLIs (`ShipArtworkTool`, `GameDataValidator`, `ShipFilterDiagnostic`) runnable without initializing JavaFX.** Retain Gradle `JavaExec` tasks and `CreateStartScripts` distributions for CI/dev, and expose operator binaries inside native bundles via `jpackage --add-launcher` with `win-console=true` (Windows) and `-Djava.awt.headless=true` sharing the same runtime image at minimal size overhead.

---

## 1. JavaFX 25 LTS vs. JavaFX 26+ Lifecycle, Artifacts, JMODs, and Licensing

### 1.1 Release Cadence and Support Timelines

OpenJFX follows the 6-month JDK cadence, with Gluon maintaining LTS lines (17, 21, 25) and publishing free signed OpenJFX SDKs, JMODs, and Maven Central artifacts funded by commercial LTS subscriptions:

| JavaFX Line | Status | GA Date | Latest Patch (as of Jan 2027) | Min JDK (`--release`) | Support Window | Recommendation for ASO |
| --- | --- | --- | --- | --- | --- | --- |
| **JavaFX 25** | **LTS (Active)** | Sep 15, 2025 | `25.0.5.1` (Nov 16, 2026) | JDK 23 | Quarterly public CPUs planned (`25.0.6` Jan 19, 2027 through `25.0.10` Jan 18, 2028 and beyond; Oracle Premier roadmap through Sep 2030) | **Target this line** — aligns directly with Java 25 LTS minimum |
| **JavaFX 26** | Non-LTS (**EOL**) | Mar 17, 2026 | `26.0.2` (Jul 21, 2026) | JDK 24 | Ended upon JavaFX 27 GA (Sep 2026) | **Do not adopt** — no longer receives security patches |
| **JavaFX 27** | Non-LTS (Current) | Sep 2026 | `27.0.1.1` (Nov 2026) | JDK 25 | Until Mar 2027 (JavaFX 28 GA) | Short-lived; only useful if a specific 27+ API is required |

**Primary sources:**
- Gluon JavaFX Roadmap & Downloads: <https://gluonhq.com/products/javafx/>
- Gluon OpenJFX 25 Release Notes & Planned Schedule: <https://gluonhq.com/products/javafx/openjfx-25-release-notes/>
- Gluon OpenJFX 26 Release Notes: <https://gluonhq.com/products/javafx/openjfx-26-release-notes/>
- Gluon October 2026 Critical Patch Update (confirming public Maven/download LTS releases `25.0.5`, `21.0.13`, `27.0.1`, and EOL of `17.0.21`): <https://gluonhq.com/news/2026-10-20-oct-2026-critical-patch-update/>
- Gluon JavaFX 26 Release Announcement (confirming `--release 24` min JDK): <https://gluonhq.com/news/javafx-26-is-now-available/>
- Oracle Java Verified Portfolio Support Roadmap (for reference on Oracle's parallel timeline): <https://www.oracle.com/java/technologies/jvp-support-roadmap.html>

### 1.2 Maven Central Coordinates and Platform Classifiers

OpenJFX publishes modular JARs to Maven Central under group `org.openjfx` (<https://repo1.maven.org/maven2/org/openjfx/>):

- **Core UI modules ASO will likely need:** `org.openjfx:javafx-base`, `org.openjfx:javafx-graphics`, `org.openjfx:javafx-controls` (and optionally `javafx-fxml` if FXML is adopted). Avoid `javafx-web` (bundles WebKit/ICU/SQLite) and `javafx-media` (bundles GStreamer/GLib) unless required, as they add substantial native binary weight and third-party CVE surface.
- **Verified Maven Central classifiers for `25.0.5.1`** (from <https://repo.maven.apache.org/maven2/org/openjfx/javafx-controls/25.0.5.1/> and parent POM <https://repo1.maven.org/maven2/org/openjfx/javafx/25.0.5.1/javafx-25.0.5.1.pom>):
  - `win` — Windows x86_64 (Gluon Supported)
  - `mac` — macOS x86_64 (Gluon Supported)
  - `mac-aarch64` — macOS ARM64 / Apple Silicon (Gluon Supported)
  - `linux` — Linux x86_64 (Gluon Supported)
  - `linux-aarch64` — Linux ARM64 (Gluon "Provided, not supported" — present on Maven Central and Gluon JMOD downloads)
  - **Absent:** `win-aarch64` is **not provided** by Gluon or on Maven Central (only BellSoft LibericaFX 25 currently ships Windows AArch64 builds, without Media/WebKit: <https://bell-sw.com/pages/supported-configurations/>).
- **Empty-stub POM trap for Gradle:** The unclassified `javafx-controls-25.0.5.1.jar` is a **306-byte empty JAR**. Its POM (<https://repo1.maven.org/maven2/org/openjfx/javafx-controls/25.0.5.1/javafx-controls-25.0.5.1.pom>) declares a dependency on `org.openjfx:javafx-controls:25.0.5.1:${javafx.platform}` plus `org.openjfx:javafx-graphics:25.0.5.1`, relying on Maven `<profiles>` in `javafx-25.0.5.1.pom` to populate `${javafx.platform}`. Because Gradle does not evaluate Maven POM profiles, declaring only `implementation("org.openjfx:javafx-controls:25.0.5.1")` resolves empty JARs; and declaring only `implementation("org.openjfx:javafx-controls:25.0.5.1:win")` still pulls the unclassified empty transitive `javafx-graphics` and `javafx-base` JARs unless classifiers are set on all transitive modules or mapped with a Gradle `ComponentMetadataRule` (see Section 2.2).

### 1.3 JavaFX JMODs vs. Maven Central JARs

JavaFX **JMODs are not published to Maven Central** (<https://repo1.maven.org/maven2/org/openjfx/>). They are distributed as platform-specific archives (`openjfx-25.0.5.1_<os>-<arch>_bin-jmods.zip`) on Gluon's OpenJFX downloads page (<https://gluonhq.com/products/javafx/>), or pre-bundled inside Liberica Full / Azul Zulu FX JDKs.

Both Maven Central modular JARs and JavaFX JMODs contain `module-info.class` and can be consumed by `jlink`, but OpenJFX's `NativeLibLoader` (<https://raw.githubusercontent.com/openjdk/jfx/jfx25/modules/javafx.graphics/src/main/java/com/sun/glass/utils/NativeLibLoader.java>) behaves very differently depending on which input you link:

- **Linked from JavaFX JMODs (Recommended for `jpackage`):** `jlink` places the native libraries directly into `${java.home}/bin/javafx/*.dll` (Windows) or `${java.home}/lib/lib*.dylib` / `lib*.so` (macOS/Linux). `NativeLibLoader.libDirForJRT()` loads them directly from the bundled runtime image with zero extraction, no disk writes to the user's home/temp directory, and clean macOS code signing/notarization. OpenJFX maintainers explicitly recommend JMODs over Maven Central JARs for `jlink`/`jpackage` (<https://mail.openjdk.org/archives/list/openjfx-dev@openjdk.org/message/5X2W7YOKTIKKGEJOYQ2T5VWFXAQRSKZH/>).
- **Linked from Maven Central modular JARs:** Native shared libraries remain stored as classpath/module resources inside `lib/modules`. At runtime, `NativeLibLoader.cacheLibrary(...)` hashes and extracts every DLL/dylib/so to `${user.home}/.openjfx/cache/<javafx.runtime.version>/<os.arch>` (falling back to `${java.io.tmpdir}/.openjfx_<user>/cache/...`) and calls `System.load(...)`. This slows first launch, writes unsigned/extracted binaries outside the app bundle (a known hazard for macOS Hardened Runtime / notarization and corporate antivirus/AppLocker rules), and should be reserved for local Gradle `run`/`test` convenience.

### 1.4 Licensing and `GPL-3.0-or-later` Compatibility

ASO is licensed under **GNU GPL v3.0 or later** (`LICENSE`, source file headers).

- **OpenJFX (`GPL-2.0-only WITH Classpath-exception-2.0`):** Verified in `openjdk/jfx` (`jfx25`) `LICENSE` (<https://raw.githubusercontent.com/openjdk/jfx/jfx25/LICENSE>), `ADDITIONAL_LICENSE_INFO` (<https://raw.githubusercontent.com/openjdk/jfx/jfx25/ADDITIONAL_LICENSE_INFO>), the OpenJDK GPLv2+CE text (<https://openjdk.org/legal/gplv2+ce.html>), and `javafx-25.0.5.1.pom` (`<name>GPLv2+CE</name>`).
  - **Compatibility with `GPL-3.0-or-later`:** While plain `GPL-2.0-only` is incompatible with GPLv3, the **Classpath Exception** explicitly grants permission *"to link this library with independent modules to produce an executable, regardless of the license terms of these independent modules, and to copy and distribute the resulting executable under terms of your choice, provided that you also meet, for each linked independent module, the terms and conditions of the license of that module"* (<https://openjdk.org/legal/gplv2+ce.html>, <https://fedoraproject.org/wiki/Licensing/GPL_Classpath_Exception>).
  - **Practical compliance when shipping a `jpackage` bundle:** Keep OpenJFX and OpenJDK unmodified (never copy-paste GPLv2+CE source into ASO's GPLv3+ source files, and never strip the Classpath Exception), retain the `legal/` notice directories generated by `jlink` inside the bundled runtime image, and provide clear pointers to the exact OpenJDK + OpenJFX upstream source tags matching any distributed binaries so both GPLv2+CE and GPLv3 Section 6 Corresponding Source obligations are unambiguously satisfied.
- **Warning — Do NOT use Oracle JavaFX downloads:** Oracle reintroduced JavaFX 25 binaries in 2026 (<https://www.oracle.com/java/technologies/downloads/javafx/>), but licenses them under the **Oracle No-Fee Terms and Conditions (NFTC)** (free only until Sep 2028, switching to the fee-bearing **Java SE OTN License** thereafter). NFTC/OTN is **not** an open-source license and violates Map #103's standing constraint. Use **Gluon OpenJFX** (or Liberica Full / Zulu CA FX), all of which are `GPLv2+CE`.
- **Other ASO runtime dependencies:**
  - Jakarta XML Binding 4.0.x (`jakarta.xml.bind-api`, `org.glassfish.jaxb:jaxb-runtime` / `jaxb-core`): **Eclipse Distribution License 1.0 (`BSD-3-Clause`)** (<https://raw.githubusercontent.com/eclipse-ee4j/jaxb-ri/master/LICENSE.md>) — GPLv3-compatible.
  - `org.apache.commons:commons-csv`: **Apache License 2.0** (<https://repo1.maven.org/maven2/org/apache/commons/commons-csv/1.14.1/commons-csv-1.14.1.pom>) — GPLv3-compatible.
  - `com.github.rjeschke:txtmark:0.13`: **Apache License 2.0** (<https://repo1.maven.org/maven2/com/github/rjeschke/txtmark/0.13/txtmark-0.13.pom>) — GPLv3-compatible.

### 1.5 Standard JDK 25 + OpenJFX JMODs vs. Liberica Full / Azul Zulu FX

Standard open-source JDK 25 (e.g., **Eclipse Temurin 25**, `GPLv2+CE`) + **Gluon OpenJFX 25 JMODs** (`GPLv2+CE`) + Maven Central `org.openjfx` JARs **completely suffices**. Neither BellSoft Liberica Full nor Azul Zulu FX is mandatory.

| Distribution Choice | License | Pros | Caveats |
| --- | --- | --- | --- |
| **Eclipse Temurin 25 + Gluon OpenJFX 25 JMODs** (Recommended baseline) | `GPLv2+CE` + `GPLv2+CE` | Widely used default in GitHub Actions (`actions/setup-java`), cleanly decouples JDK and JavaFX patch cycles, works with standard Gradle toolchains. | CI downloads/caches one Gluon JMOD ZIP per target OS/arch. Temurin 25 enables **JEP 493** (`--enable-linkable-runtime`) and omits `$JAVA_HOME/jmods` (<https://adoptium.net/news/2025/09/eclipse-temurin-25-available/>) — native host `jlink` still works automatically from the runtime image (`jrt:`) while reading JavaFX JMODs from `--module-path`, though third-party plugins that hardcode `$JAVA_HOME/jmods` break (see Section 2). |
| **BellSoft Liberica JDK 25 Full** | `GPLv2+CE` | OpenJFX 25 JMODs are pre-integrated in the JDK; `jlink` and `jpackage` find `javafx.*` automatically with zero extra download step; uniquely supports Windows AArch64 (<https://bell-sw.com/pages/supported-configurations/>). | Ties contributors/CI to one specific JDK vendor/flavor; JavaFX patch version tracks BellSoft's JDK release cycle. |
| **Azul Zulu 25 CA FX** | `GPLv2+CE` (CA only; SA is commercial) | OpenJFX 25 pre-integrated; TCK-certified Community Availability builds (<https://docs.azul.com/core/tpls/october-2025/zulu25_jfx_tpl.html>). | Same vendor-flavor coupling; must explicitly select free Community Availability (CA) builds. |

---

## 2. Gradle 9.7+ Kotlin DSL + JavaFX 25+ & `jlink` / `jpackage` Tooling

ASO uses **Gradle 9.7.1** with Kotlin DSL and a Java 25 toolchain (`gradle/wrapper/gradle-wrapper.properties`, `build.gradle.kts`, `docs/adr/0002-gradle-kotlin-dsl-build.md`).

### 2.1 Compatibility Audit of Existing Plugins on Gradle 9.7+ & JDK 25

| Plugin | Latest Release | Gradle 9.7+ Compatibility | Key Issues & Risks | Verdict |
| --- | --- | --- | --- | --- |
| **`org.openjfx.javafxplugin`** | `0.1.0` (Sep 4, 2023) | **Poor / Stale** | No Plugin Portal release in >3 years (<https://plugins.gradle.org/plugin/org.openjfx.javafxplugin>, <https://github.com/openjfx/javafx-gradle-plugin/issues/179>). Configuration Cache fix (PR `#170`, merged May 2025) remains unreleased. Uses deprecated `Map.of("name", ...)` dependency notation under Gradle 9 when `sdk` is set (`#181`, fatal in Gradle 10). PR `#182` (open as of Dec 2026) notes `:non-modular:run` fails on JDK 25 + Gradle 9.8.1 (<https://github.com/openjfx/javafx-gradle-plugin/pull/182>). Lacks newer module names (`jdk.jsobject` `#180`, incubator modules `#177`). | **Do not use.** |
| **`org.beryx.jlink`** | `4.2.0` on Plugin Portal (Oct 30, 2026); docs `4.2.1` | **Good** (Gradle 8.14.4+, Gradle 9 & 10, Java 17–26/27, Configuration Cache ✓) | Actively maintained (<https://github.com/beryx/badass-jlink-plugin/releases>, <https://plugins.gradle.org/plugin/org.beryx.jlink>). **However:** implicitly applies `application` plugin, targets modular apps by merging all non-modular JARs into one synthetic uber-module, and still has open issue `#315` for automatic module detection on JEP 493 JDKs like Temurin 25 without `$JAVA_HOME/jmods` (<https://github.com/beryx/badass-jlink-plugin/issues/315>). | Optional only if adopting full JPMS + synthetic merged module; unnecessary complexity for ASO. |
| **`org.beryx.runtime`** | `2.0.1` (Nov 6, 2025) | **Partial** (Gradle 9 `ExecOperations` fixed in `2.0.0`, Java 25 supported) | Fixed removed `Project.exec` in Gradle 9 (<https://github.com/beryx/badass-runtime-plugin/issues/155>, commit `e256391`). **However:** `SuggestedModulesBuilder` still breaks on JEP 493 JDKs like Temurin 24/25 without `$JAVA_HOME/jmods` unless `modules` are manually specified (<https://github.com/beryx/badass-runtime-plugin/issues/161>); Plugin Portal does not list Configuration Cache certification (<https://plugins.gradle.org/plugin/org.beryx.runtime>). | Unnecessary wrapper over two straightforward JDK CLI calls. |
| **Direct Gradle `Exec` + `Sync` tasks + `ComponentMetadataRule`** | Built into Gradle 9.7.1 | **100% Native** (Configuration Cache ✓, JEP 493 ✓, JDK 25 ✓) | Zero third-party plugin maintenance risk; matches ASO's existing `build.gradle.kts` style (`Sync`, `JavaExec`, `javaToolchains`); exposes exact JDK 25 `jlink`/`jpackage` flags without plugin lag. | **Recommended.** |

### 2.2 Plugin-Free JavaFX Dependency Resolution in Gradle 9.7.1 Kotlin DSL

Instead of `org.openjfx.javafxplugin`, register a `@CacheableRule` `ComponentMetadataRule` (using Gradle's official variant-aware native JAR pattern: <https://docs.gradle.org/current/userguide/component_metadata_rules.html>; same core mechanism introduced in `javafx-gradle-plugin` PR #151: <https://github.com/openjfx/javafx-gradle-plugin/pull/151>):

```kotlin
import org.gradle.api.artifacts.ComponentMetadataContext
import org.gradle.api.artifacts.ComponentMetadataRule
import org.gradle.api.artifacts.CacheableRule
import org.gradle.api.model.ObjectFactory
import org.gradle.nativeplatform.MachineArchitecture
import org.gradle.nativeplatform.OperatingSystemFamily
import javax.inject.Inject

@CacheableRule
abstract class JavaFxNativeVariantRule : ComponentMetadataRule {
    @get:Inject abstract val objects: ObjectFactory

    private data class Target(val os: String, val arch: String, val classifier: String)
    private val targets = listOf(
        Target(OperatingSystemFamily.WINDOWS, MachineArchitecture.X86_64, "win"),
        Target(OperatingSystemFamily.MACOS,   MachineArchitecture.X86_64, "mac"),
        Target(OperatingSystemFamily.MACOS,   MachineArchitecture.ARM64,  "mac-aarch64"),
        Target(OperatingSystemFamily.LINUX,   MachineArchitecture.X86_64, "linux"),
        Target(OperatingSystemFamily.LINUX,   MachineArchitecture.ARM64,  "linux-aarch64"),
    )

    override fun execute(context: ComponentMetadataContext) {
        val id = context.details.id
        for (base in listOf("compile", "runtime")) {
            for (t in targets) {
                context.details.maybeAddVariant("${t.classifier}-${base}", base) {
                    attributes {
                        attribute(OperatingSystemFamily.OPERATING_SYSTEM_ATTRIBUTE, objects.named(t.os))
                        attribute(MachineArchitecture.ARCHITECTURE_ATTRIBUTE, objects.named(t.arch))
                    }
                    withFiles {
                        removeAllFiles() // Drop the 306-byte empty stub JAR
                        addFile("${id.name}-${id.version}-${t.classifier}.jar")
                    }
                }
            }
        }
    }
}
```

Configure `compileClasspath`, `runtimeClasspath`, `testCompileClasspath`, and `testRuntimeClasspath` with the host `OperatingSystemFamily` and `MachineArchitecture` attributes, and apply `withModule<JavaFxNativeVariantRule>(...)` for `javafx-base`, `javafx-graphics`, `javafx-controls` (and `javafx-fxml` if used). Then standard `implementation("org.openjfx:javafx-controls:25.0.5.1")` resolves all transitive platform JARs cleanly, works with Gradle 9's Configuration Cache, and never pulls the 306-byte stub JARs.

### 2.3 Direct Gradle 9 `Exec` Tasks for `jlink` and `jpackage`

Gradle 9's `Exec` task (<https://docs.gradle.org/current/dsl/org.gradle.api.tasks.Exec.html>) paired with `javaToolchains.launcherFor` (<https://docs.gradle.org/current/userguide/toolchains.html>) resolves the exact JDK 25 `bin/jlink` and `bin/jpackage` binaries cleanly:

```kotlin
val jdk25Home = javaToolchains.launcherFor {
    languageVersion = JavaLanguageVersion.of(25)
}.map { it.metadata.installationPath }

val jfxJmodsDir = providers.gradleProperty("javafx.jmods.dir")
    .orElse(providers.environmentVariable("PATH_TO_FX_MODS"))

val customRuntimeDir = layout.buildDirectory.dir("jpackage/runtime")
val jpackageInputDir = layout.buildDirectory.dir("jpackage/input")
val jpackageAppImageDir = layout.buildDirectory.dir("jpackage/app-image")

val stageJpackageInput = tasks.register<Sync>("stageJpackageInput") {
    dependsOn(tasks.jar)
    from(tasks.jar.flatMap { it.archiveFile })
    // Exclude org.openjfx JARs from classpath input because JavaFX is linked via JMODs into runtime/
    from(configurations.runtimeClasspath.map { cp ->
        cp.filter { !it.name.startsWith("javafx-") }
    })
    // Bundle read-only seed GameData inside $APPDIR/data uniformly on Windows, macOS, and Linux
    from("data") {
        include("*.csv", "hashes.md5")
        into("data")
    }
    into(jpackageInputDir)
}

val buildCustomRuntime = tasks.register<Exec>("buildCustomRuntime") {
    outputs.dir(customRuntimeDir)
    val jmods = jfxJmodsDir
    val outDir = customRuntimeDir
    val jlinkExe = jdk25Home.map { it.file("bin/jlink").asFile.absolutePath }
    doFirst {
        outDir.get().asFile.deleteRecursively() // jlink fails if --output already exists
        executable = jlinkExe.get()
        args(
            "--module-path", jmods.get(), // JEP 493 links JDK modules from jrt: when java.base is absent here
            "--add-modules", listOf(
                "java.base",
                "java.compiler",    // required by org.glassfish.jaxb.core if JAXB is used
                "java.desktop",     // required by javafx.base, javafx.graphics, org.glassfish.jaxb.runtime
                "java.logging",
                "java.net.http",    // GitHub GameData Refresh & Ship Artwork acquisition
                "java.xml",         // XML / JAXB / javafx.graphics
                "jdk.crypto.ec",    // REQUIRED for HTTPS/TLS (JDK 25 jpackage omits --bind-services)
                "jdk.unsupported",  // required by javafx.graphics in JavaFX 25 (removed in JavaFX 26/27+)
                "javafx.controls",
            ).joinToString(","),
            "--strip-debug",
            "--no-header-files",
            "--no-man-pages",
            "--strip-native-commands",
            "--compress=zip-6",     // Note: --compress=2 is deprecated in JDK 21+/25
            "--output", outDir.get().asFile.absolutePath,
        )
    }
}

val buildAppImage = tasks.register<Exec>("buildAppImage") {
    dependsOn(stageJpackageInput, buildCustomRuntime)
    inputs.dir(jpackageInputDir)
    inputs.dir(customRuntimeDir)
    outputs.dir(jpackageAppImageDir)
    val jpackageExe = jdk25Home.map { it.file("bin/jpackage").asFile.absolutePath }
    val jarName = tasks.jar.flatMap { it.archiveFileName }
    doFirst {
        jpackageAppImageDir.get().asFile.deleteRecursively()
        executable = jpackageExe.get()
        args(
            "--type", "app-image",
            "--name", "STO-ASO",
            "--app-version", "1.0.5", // Must be numeric MAJOR.MINOR.PATCH (no -SNAPSHOT) for MSI/PKG/DMG
            "--input", jpackageInputDir.get().asFile.absolutePath,
            "--main-jar", jarName.get(),
            "--main-class", "com.kor.admiralty.ui.AdmiraltyConsole",
            "--runtime-image", customRuntimeDir.get().asFile.absolutePath,
            "--java-options", "--enable-native-access=javafx.graphics",
            "--java-options", "-Daso.bundled.data.dir=\$APPDIR/data",
            "--dest", jpackageAppImageDir.get().asFile.absolutePath,
        )
    }
}
```

**JDK 25 packaging prerequisites and quirks to note:**
- **No cross-platform packaging:** `jpackage` must run on the target OS/architecture (`windows-latest`, `macos-15`/`macos-14` arm64 + x64, `ubuntu-latest` in GitHub Actions) (<https://docs.oracle.com/en/java/javase/25/jpackage/packaging-overview.html>).
- **Windows installer tooling:** JDK 24+ / JDK 25 `jpackage` supports **WiX Toolset v4 and v5** in addition to v3 (auto-selecting the newest installed version; <https://bugs.openjdk.org/browse/JDK-8333576>, <https://bugs.openjdk.org/browse/JDK-8319457>).
- **Linux installer tooling:** `deb` requires `fakeroot`; `rpm` requires `rpm-build`.
- **macOS installer tooling:** `dmg` / `pkg` customization (`--icon`) and `--mac-sign` require Xcode command-line tools.
- **`--app-version` format:** Windows MSI and macOS PKG/Info.plist reject `-SNAPSHOT` suffixes; derive a clean numeric version (e.g., `1.0.5`) for `jpackage` while keeping `1.0.5-SNAPSHOT` in `build.gradle.kts` if desired.
- **Deprecated `--compress` levels:** In JDK 21+/25 `jlink`, `--compress=2` is deprecated for removal; use `--compress=zip-6` (default zip level) or `zip-0`..`zip-9` (verified via `jlink --help` and JDK 25 specs).

---

## 3. JPMS (`module-info.java`) vs. Non-Modular Classpath & Jakarta JAXB 4.x

### 3.1 Exact JavaFX 25+ Behavior on Classpath vs. Module Path

1. **Runtime unsupported-configuration warning (`PlatformImpl.java`):** In OpenJFX 25 (<https://raw.githubusercontent.com/openjdk/jfx/jfx25/modules/javafx.graphics/src/main/java/com/sun/javafx/application/PlatformImpl.java>, originally `JDK-8256362` commit <https://github.com/openjdk/jfx/commit/1d4599735cbd130ea6abf624f70961fe16d60edd>), `PlatformImpl.startup(...)` verifies:
   ```java
   if (!module.isNamed()
           || !"javafx.graphics".equals(module.getName())
           || moduleDesc == null
           || moduleDesc.isAutomatic()
           || moduleDesc.isOpen()) {
       Logging.getJavaFXLogger().warning(
           "Unsupported JavaFX configuration: classes were loaded from '" + module + "'...");
   }
   ```
   Loading JavaFX JARs on the classpath (or shading them into a fat JAR) puts them in the unnamed module and always logs this warning.
2. **JDK 25 launcher abort (`sun.launcher.LauncherHelper`):** On JDK 11 through JDK 26 (including **JDK 25**), `LauncherHelper.checkAndLoadMain` inspects whether the main class subclasses `javafx.application.Application`. If so, `FXHelper.setFXLaunchParameters` requires `ModuleLayer.boot().findModule("javafx.graphics")` to be present; otherwise the JVM aborts before `main()` with:
   ```
   Error: JavaFX runtime components are missing, and are required to run this application
   ```
   A separate non-`Application` launcher class (`Launcher.main` calling `Application.launch(App.class, args)`) bypasses `LauncherHelper`'s check on classpath, *but* still triggers `PlatformImpl`'s unsupported-configuration warning. (Note: `JDK-8248122` / PR <https://github.com/openjdk/jdk/pull/31016> in JDK 27 changes `LauncherHelper` to fall back to normal `main` invocation instead of aborting, but OpenJFX Lead Kevin Rushforth explicitly reiterated in that PR that running JavaFX on the classpath remains **unsupported** and may be deprecated for removal in the future.)
3. **JEP 472 (JDK 24/25) restricted JNI warning — `--enable-native-access` is required:** Under JEP 472 (<https://openjdk.org/jeps/472>) and JavaFX release note `JDK-8347744` (<https://bugs.openjdk.org/browse/JDK-8347744>, <https://github.com/openjdk/jfx/blob/master/doc-files/release-notes-24.md>), `com.sun.glass.utils.NativeLibLoader` in `javafx.graphics` invokes `System::load`, which emits a multi-line restricted-method warning on JDK 24/25 (and will throw an exception in a future JDK) unless native access is granted:
   - Named module / `jlink` runtime (supported): `--enable-native-access=javafx.graphics` (plus `,javafx.media,javafx.web` if those modules are ever added).
   - Classpath (unsupported): `--enable-native-access=ALL-UNNAMED`.
   - In `jpackage`: pass `--java-options --enable-native-access=javafx.graphics` (or embed it in the `jlink` runtime via `--add-options`).

### 3.2 ASO Dependency Audit for JPMS and `jlink`

`jlink` **refuses automatic modules** (`Error: automatic module cannot be used with jlink`) because automatic modules have no explicit `requires` graph (<https://mail.openjdk.org/archives/list/core-libs-dev@openjdk.org/thread/6G4RSYLRPHTLD3MVRGG6HJFR3AAZCVR5/>). Inspecting `build.gradle.kts` and ASO's production imports shows:

| Dependency in `build.gradle.kts` | Used By | JPMS Status | Impact on `jlink` / JPMS |
| --- | --- | --- | --- |
| `org.swinglabs.swingx:swingx-all:1.6.4` | `ui/shipfilter/ShipFilterView.java` (`JXTaskPane`) | Plain legacy JAR (no module info) | **Removed** during Swing-to-JavaFX migration. |
| `org.apache.commons:commons-csv:1.3` | `io/GameDataIngestion.java` | Plain JAR (no `module-info.class`, no `Automatic-Module-Name`). Even latest `1.14.1` only adds `Automatic-Module-Name: org.apache.commons.csv` (<https://issues.apache.org/jira/browse/CSV-292>, `1.14.1` POM) — still **not** an explicit module! | **Blocks direct `jlink` of app module** unless kept off `jlink`'s input (Hybrid mode), placed in `$APPDIR/mods`, patched with a synthetic `module-info.class`, or replaced. |
| `com.github.rjeschke:txtmark:0.13` | `ui/renderers/StarshipTraitCellRenderer.java` (`Processor`) | Plain Java 6 JAR from 2015 (no `module-info.class`, no `Automatic-Module-Name`) | **Blocks direct `jlink` of app module** (and has an unstable filename-derived automatic module name `txtmark`). |
| `jakarta.xml.bind:jakarta.xml.bind-api:2.3.3` + `org.glassfish.jaxb:jaxb-runtime:2.3.9` | `io/AdmiralsStore.java` (`javax.xml.bind.*`) | Legacy `javax.xml.bind` 2.3.x | Upgrading to **Jakarta XML Binding 4.0.x** (`jakarta.xml.bind:jakarta.xml.bind-api:4.0.6` + `org.glassfish.jaxb:jaxb-runtime:4.0.10`) provides explicit JPMS modules (`jakarta.xml.bind`, `jakarta.activation`, `org.glassfish.jaxb.core`, `org.glassfish.jaxb.runtime`) and fixes `CVE-2026-92877` & `CVE-2026-148633` (<https://github.com/eclipse-ee4j/jaxb-ri/releases>). |

### 3.3 Comparison of Three Packaging / Modularity Architectures

| Dimension | Option A: Hybrid (`jlink` JDK + JavaFX JMODs; non-modular app JAR + deps in `jpackage --input`) — **Recommended** | Option B: Modular App on External Module Path (`jpackage --runtime-image <jfx-jre> --module-path <mods> -m ...`) | Option C: Fully Linked JPMS App (`jpackage -m ...` without `--runtime-image`, or `badass-jlink-plugin`) |
| --- | --- | --- | --- |
| JavaFX in boot layer as named modules? | **Yes** (zero unsupported-config warnings; no dummy launcher needed) | **Yes** | **Yes** |
| `--enable-native-access=javafx.graphics` | Works cleanly | Works cleanly | Works cleanly |
| Automatic-module deps (`commons-csv`, `txtmark`) | **Works natively** on classpath (`$APPDIR/*.jar`) | Works in `$APPDIR/mods` (requires `commons-csv >= 1.10.0`; `txtmark` gets unstable filename module name) | **Fails `jlink`** unless every non-modular dep is replaced, patched (`extra-java-module-info`), or synthetically merged (`badass-jlink-plugin`) |
| Jakarta JAXB 4.x JPMS friction (`opens` / `ServiceLoader`) | **None** (unnamed module is open to reflection; classpath `META-INF/services` resolves `JAXBContextFactory` automatically) | Requires `opens com.kor.admiralty.io to jakarta.xml.bind;` + explicit provider modules in module path | Requires `opens ... to jakarta.xml.bind;` + explicit `--add-modules org.glassfish.jaxb.runtime` (since JDK 25 dropped `--bind-services`) |
| `AppBootstrap` `CodeSource` URL | `file:///.../app/Admiralty.jar` | `file:///.../app/mods/Admiralty.jar` | **`jrt:/com.kor.admiralty`** (not on default `file:` filesystem!) |
| Local dev (`./gradlew run`, `./gradlew test`) | Put `javafx.*` on `--module-path` + `--add-modules javafx.controls` + `--enable-native-access=javafx.graphics`; app & deps stay on classpath | Gradle `inferModulePath = true` puts all named/auto modules on `--module-path`; `test` requires `--patch-module` / whitebox setup for package-private tests (like `ArchitectureTest`!) | Same Gradle test/JPMS overhead + synthetic module patching |

**Key takeaway:** Option A (Hybrid) delivers **every runtime and packaging benefit of modular JavaFX** — zero warnings, native JMOD linking, small custom JRE, JEP 472 compliance — with **zero JPMS friction** against ASO's `commons-csv`, `txtmark`, JAXB reflection, and extensive package-private JUnit tests (`test/com/kor/admiralty/ArchitectureTest.java`, `AppBootstrapTest`, etc.). Note that in Gradle 9, adding `module-info.java` automatically flips `java.modularity.inferModulePath = true` (<https://docs.gradle.org/current/userguide/java_library_plugin.html>), which immediately requires every third-party dependency to have at least an `Automatic-Module-Name` and changes how package-private tests execute.

### 3.4 Jakarta XML Binding (JAXB) 4.x Reflection/`opens` & `ServiceLoader` Nuances

If ASO upgrades `AdmiralsStore.java` (`src/com/kor/admiralty/io/AdmiralsStore.java`) from `javax.xml.bind` 2.3.x to Jakarta XML Binding 4.0.x (`jakarta.xml.bind:jakarta.xml.bind-api:4.0.6` + `org.glassfish.jaxb:jaxb-runtime:4.0.10`), and if JPMS (`module-info.java`) is ever enabled:

1. **Package `opens` for private JAXB DTOs:** `AdmiralsStore` binds `private static final class PersistedAdmirals` and `PersistedAdmiral` in package `com.kor.admiralty.io` (`src/com/kor/admiralty/io/AdmiralsStore.java:291-405`). Verified directly in `jakarta.xml.bind`'s `ModuleUtil.delegateAddOpensToImplModule(...)` (<https://github.com/eclipse-ee4j/jaxb-api/blob/master/api/src/main/java/jakarta/xml/bind/ModuleUtil.java>) and the Jakarta XML Binding 4.0 Spec §4.9 (<https://jakarta.ee/specifications/xml-binding/4.0/jakarta-xml-binding-spec-4.0.pdf>):
   - `ModuleUtil` asserts `classModule.isOpen(packageName, jaxbModule)` and throws `JAXBException` if closed.
   - Once open to `jakarta.xml.bind`, `ModuleUtil` automatically calls `classModule.addOpens(packageName, implModule)` to delegate openness to the discovered implementation module (`org.glassfish.jaxb.runtime`).
   - Therefore, a `module-info.java` only needs:
     ```java
     requires jakarta.xml.bind;
     opens com.kor.admiralty.io to jakarta.xml.bind;
     ```
2. **`ServiceLoader` discovery and JDK 25's `--bind-services` removal (`JDK-8345185`):**
   - `jakarta.xml.bind`'s `module-info.java` declares `uses jakarta.xml.bind.JAXBContextFactory;` (<https://raw.githubusercontent.com/eclipse-ee4j/jaxb-api/master/api/src/main/java/module-info.java>).
   - `org.glassfish.jaxb.runtime`'s `module-info.java` declares `provides jakarta.xml.bind.JAXBContextFactory with org.glassfish.jaxb.runtime.v2.JAXBContextFactory;` (<https://github.com/eclipse-ee4j/jaxb-ri/blob/master/jaxb-ri/runtime/impl/src/main/java/module-info.java>).
   - **Critical JDK 25 change:** Starting in JDK 25, **`jpackage` no longer passes `--bind-services` to `jlink` by default** (<https://www.oracle.com/java/technologies/javase/25-relnote-issues.html>, `JDK-8345185` / <https://bugs.openjdk.org/browse/JDK-8347535>, <https://docs.oracle.com/en/java/javase/25/jpackage/packaging-overview.html>).
   - Consequently, if JAXB is on the module path or linked via `jlink`, `requires jakarta.xml.bind;` alone will **not** link `org.glassfish.jaxb.runtime` (or `com.sun.activation.registries` from `org.eclipse.angus:angus-activation` for `jakarta.activation`) — `JAXBContext.newInstance(...)` will fail at runtime with `JAXBException: Implementation of Jakarta XML Binding-API has not been found`.
   - **Fix:** Either explicitly include `org.glassfish.jaxb.runtime` (and `com.sun.activation.registries`) in `--add-modules` (recommended — keeps the runtime image lean instead of pulling in every JDK service provider such as `jdk.compiler`, `jdk.javadoc`, `jdk.localedata`), or pass `--bind-services`.
3. **Hidden JDK modules required by JAXB 4.0.x and ASO's HTTP clients:**
   - `org.glassfish.jaxb.core` declares `requires java.compiler; requires java.logging; requires transitive java.xml;` (<https://raw.githubusercontent.com/eclipse-ee4j/jaxb-ri/master/jaxb-ri/core/src/main/java/module-info.java>).
   - `org.glassfish.jaxb.runtime` declares `requires java.desktop; requires java.logging; requires transitive java.xml;` (<https://github.com/eclipse-ee4j/jaxb-ri/blob/master/jaxb-ri/runtime/impl/src/main/java/module-info.java>).
   - Because ASO's **GameData Refresh** (`src/com/kor/admiralty/io/GameDataRefresh.java`) and **Ship Artwork** acquisition (`src/com/kor/admiralty/ui/artwork/ShipArtwork.java` using `java.net.http.HttpClient`) connect to GitHub over HTTPS, any custom `jlink` image built without `--bind-services` **must explicitly add `jdk.crypto.ec`** alongside `java.net.http` so elliptic-curve TLS cipher suites succeed at runtime.
   - *(Note on Option A Hybrid: keeping `jakarta.xml.bind-api` + `jaxb-runtime` on `jpackage`'s classpath means `ServiceLoader` finds `META-INF/services/jakarta.xml.bind.JAXBContextFactory` automatically without `--bind-services`, as long as `java.xml`, `java.logging`, `java.compiler`, and `java.desktop` are in the `jlink` runtime image.)*

---

## 4. `java.desktop` Module Impact

### 4.1 Primary-Source Verification of OpenJFX Module Descriptors

Contrary to a common misconception that only `javafx.swing` pulls in `java.desktop`, inspecting the actual `module-info.java` descriptors in `openjdk/jfx` (`jfx25` and `master`) proves that **`java.desktop` is an unconditional, mandatory dependency of core JavaFX**:

| Module | `jfx25` `module-info.java` `requires` | `master` (JFX 26/27+) `requires` | Why `java.desktop` Is Required |
| --- | --- | --- | --- |
| **`javafx.base`** | `requires java.desktop;`<br>`requires static jdk.jfr;` | `requires java.desktop;`<br>`requires static jdk.jfr;` | `javafx.beans.property.adapter.*` interoperates with `java.beans.*` (in `java.desktop`) (<https://bugs.openjdk.org/browse/JDK-8240844>). |
| **`javafx.graphics`** | `requires java.desktop;`<br>`requires java.xml;`<br>`requires jdk.unsupported;`<br>`requires transitive javafx.base;` | `requires java.desktop;`<br>`requires java.xml;`<br>`requires transitive javafx.base;` *(removed `jdk.unsupported`)* | `javafx.print` is implemented atop Java2D printing; `Image` loading falls back to `javax.imageio` (e.g., TIFF); `HostServices::showDocument` uses `java.awt.Desktop` (<https://mail.openjdk.org/pipermail/openjfx-dev/2025-November/057216.html>, <https://www.mail-archive.com/openjfx-dev@openjdk.java.net/msg22341.html>). |
| **`javafx.controls`** | `requires transitive javafx.base;`<br>`requires transitive javafx.graphics;` | Same | Transitively pulls `java.desktop` (plus `java.datatransfer` and `java.prefs`). |
| **`javafx.swing`** | `requires transitive java.desktop;`<br>`requires java.datatransfer;`<br>`requires jdk.unsupported.desktop;`<br>`requires transitive javafx.graphics;` | Same | Public Swing/AWT interop APIs (`SwingNode`, `JFXPanel`). |

**Primary sources:**
- `jfx25` `javafx.base/module-info.java`: <https://raw.githubusercontent.com/openjdk/jfx/jfx25/modules/javafx.base/src/main/java/module-info.java>
- `jfx25` `javafx.graphics/module-info.java`: <https://raw.githubusercontent.com/openjdk/jfx/jfx25/modules/javafx.graphics/src/main/java/module-info.java>
- `jfx25` `javafx.controls/module-info.java`: <https://raw.githubusercontent.com/openjdk/jfx/jfx25/modules/javafx.controls/src/main/java/module-info.java>
- `jfx25` `javafx.swing/module-info.java`: <https://raw.githubusercontent.com/openjdk/jfx/jfx25/modules/javafx.swing/src/main/java/module-info.java>
- `master` `javafx.base` & `javafx.graphics`: <https://raw.githubusercontent.com/openjdk/jfx/master/modules/javafx.base/src/main/java/module-info.java>, <https://raw.githubusercontent.com/openjdk/jfx/master/modules/javafx.graphics/src/main/java/module-info.java>

**Upstream status:** In November 2025, PR `openjdk/jfx#1958` (`JDK-8240844`) proposed changing `requires java.desktop;` to `requires static java.desktop;` in both `javafx.base` and `javafx.graphics` (<https://mail.openjdk.org/pipermail/openjfx-dev/2025-November/057180.html>). OpenJFX Lead Kevin Rushforth rejected making it static in `javafx.graphics` because Java2D printing and ImageIO are hidden implementation details whose omission would cause unexpected runtime failures (<https://mail.openjdk.org/pipermail/openjfx-dev/2025-November/057216.html>). Thus `java.desktop` will remain mandatory in JavaFX 25 LTS and foreseeable mainline JavaFX releases. (Separately, `org.glassfish.jaxb.runtime` also declares `requires java.desktop;`.)

### 4.2 Measured `jlink` Runtime Image Size Impact

Both an upstream JDK 25 benchmark and a local Windows x64 `jlink` check confirm the size cost of `java.desktop` (plus its transitive `java.datatransfer` and `java.prefs`):

| Benchmark | Modules Included | `jlink` Options | With `java.desktop` | Without `java.desktop` | Delta |
| --- | --- | --- | --- | --- | --- |
| **Upstream JDK 25 / Windows 11** (`openjdk/jfx#1958`, Nov 2025; <https://mail.openjdk.org/pipermail/openjfx-dev/2025-November/057180.html>) | App + `javafx.base`, `javafx.graphics`, `javafx.controls`, `javafx.fxml` + JDK deps | `--compress=zip-6`, `--strip-debug`, `--no-header-files`, `--no-man-pages` | `70,009,288 B` (**66.77 MiB**) | `57,266,538 B` (**54.61 MiB**) | **-12.15 MiB (-18.2%)** |
| **Local Windows x64 verification** (host JDK 26.0.2 `jlink`, non-JavaFX base) | `java.base`, `java.logging`, `java.net.http`, `java.xml`, `jdk.crypto.ec` (± `java.desktop`) | `--compress=zip-6`, `--strip-debug`, `--no-header-files`, `--no-man-pages`, `--strip-native-commands` | `50,385,747 B` (**48.05 MiB**) | `37,737,120 B` (**35.99 MiB**) | **-12.06 MiB** |

### 4.3 Codebase Implications for ASO

In `src/com/kor/admiralty`, outside Swing UI classes, `java.desktop` is currently pulled in by:
- `java.beans.PropertyChangeSupport` / `PropertyChangeListener` in `src/com/kor/admiralty/beans/Admiral.java` and `src/com/kor/admiralty/beans/Admirals.java`
- `java.awt.image.BufferedImage`, `java.awt.Graphics2D`, `javax.imageio.ImageIO` in `src/com/kor/admiralty/ui/artwork/ArtworkComposition.java`, `ArtworkPng.java`, `ShipArtworkArchive.java`, `ShipArtwork.java`, `ShipArtworkTool.java`, `GithubArtwork.java`, `LegacyArtworkMigration.java` (plus `javax.swing.ImageIcon` and `SwingUtilities.invokeLater` in `ShipArtwork.java` and `ArtworkHandle.java`).

**Strategic takeaway:**
- Do **not** spend effort replacing `PropertyChangeSupport` or `BufferedImage`/`ImageIO` *for `jlink` size savings* — JavaFX 25 forces `java.desktop` into the runtime image regardless.
- For **Ship Artwork**, keep the headless `BufferedImage`/`ImageIO` composition and `ShipArtworkArchive` pipeline intact (it works cleanly in headless `ShipArtworkTool` and unit tests without starting JavaFX!) and only replace the Swing presentation seam (`ImageIcon` / `ArtworkHandle` / `SwingUtilities.invokeLater`) with a JavaFX `Image` / `Platform.runLater` adapter (or pass raw PNG bytes / `WritableImage` without pulling in `javafx.swing` and `jdk.unsupported.desktop`).

---

## 5. `jpackage` Directory Layouts & ADR-0001 Interaction

### 5.1 Official JDK 25 `jpackage` Installed Layouts

Verified from the Oracle JDK 25 Packaging Tool User's Guide (<https://docs.oracle.com/en/java/javase/25/jpackage/packaging-overview.html>, <https://docs.oracle.com/en/java/javase/25/jpackage/basic-packaging.html>):

| Platform | Formats | Default Install Directory | Generated Layout (`--input` + `--main-jar Admiralty.jar`) | `$ROOTDIR` / `$BINDIR` / `$APPDIR` Macros (`AppLauncher.cpp`) |
| --- | --- | --- | --- | --- |
| **Windows** | `app-image`, `msi`, `exe` (default `exe`) | `C:\Program Files\<name>\` (or `%LOCALAPPDATA%\<name>\` with `--win-per-user-install`) | `<root>\<name>.exe`<br>`<root>\app\<name>.cfg`<br>`<root>\app\Admiralty.jar` (+ deps)<br>`<root>\runtime\...` | `$ROOTDIR` = `<root>`<br>`$BINDIR` = `<root>`<br>`$APPDIR` = `<root>\app` |
| **macOS** | `app-image` (`.app`), `dmg` (default), `pkg` | `/Applications/<name>.app` | `<name>.app/Contents/Info.plist`<br>`Contents/MacOS/<name>`<br>`Contents/Resources/`<br>`Contents/app/<name>.cfg`<br>`Contents/app/Admiralty.jar`<br>`Contents/runtime/Contents/Home/...` | `$ROOTDIR` = `<name>.app`<br>`$BINDIR` = `.../Contents/MacOS`<br>`$APPDIR` = `.../Contents/app` |
| **Linux** | `app-image`, `deb` (Debian default), `rpm` (RPM default) | `/opt/<name>/` | `/opt/<name>/bin/<name>`<br>`/opt/<name>/lib/app/<name>.cfg`<br>`/opt/<name>/lib/app/Admiralty.jar`<br>`/opt/<name>/lib/runtime/...` | `$ROOTDIR` = `/opt/<name>`<br>`$BINDIR` = `/opt/<name>/bin`<br>`$APPDIR` = `/opt/<name>/lib/app` |

Additionally, `jpackage`'s native launcher unconditionally injects **`-Djpackage.app-path=<full-path-to-launcher-executable>`** into the JVM on all three platforms (<https://raw.githubusercontent.com/openjdk/jdk/jdk25/src/jdk.jpackage/share/native/applauncher/JvmLauncher.cpp>, line 104) and expands `$APPDIR`, `$BINDIR`, and `$ROOTDIR` inside `--java-options` and `--arguments` (<https://raw.githubusercontent.com/openjdk/jdk/jdk25/src/jdk.jpackage/share/native/applauncher/AppLauncher.cpp>, lines 155–158; <https://docs.oracle.com/en/java/javase/25/docs/specs/man/jpackage.html>).

### 5.2 Tracing `AppBootstrap.candidateExecutableDirectory(...)` in Every `jpackage` Layout

In `src/com/kor/admiralty/AppBootstrap.java:181-214`, ASO currently computes:
```java
CodeSource codeSource = AppBootstrap.class.getProtectionDomain().getCodeSource();
Path location = Path.of(codeSourceLocation.toURI());
if (Files.isRegularFile(location) && location.getParent() != null) {
    return location.getParent();
}
return location;
```

Tracing that exact logic across `jpackage` modes:

1. **Non-modular `jpackage` (`--input` + `--main-jar Admiralty.jar`, Option A Hybrid):**
   - Windows: `CodeSource` is `file:///C:/Program%20Files/STO-ASO/app/Admiralty.jar` → returns **`C:\Program Files\STO-ASO\app`** (the `app/` subdirectory, *not* `C:\Program Files\STO-ASO` beside `STO-ASO.exe`).
   - macOS: `CodeSource` is `file:///Applications/STO-ASO.app/Contents/app/Admiralty.jar` → returns **`/Applications/STO-ASO.app/Contents/app`** (inside the signed `.app` bundle).
   - Linux: `CodeSource` is `file:///opt/sto-aso/lib/app/Admiralty.jar` → returns **`/opt/sto-aso/lib/app`** (under root-owned `/opt`).
2. **Modular `jpackage` with `--runtime-image` + `--module-path` (Option B):**
   - `jpackage` copies application JARs into `$APPDIR/mods/` (<https://docs.oracle.com/en/java/javase/25/jpackage/support-application-features.html>), so `CodeSource` returns **`.../app/mods`** — one directory deeper than `$APPDIR`.
3. **Fully linked modular `jpackage` (`--module com.kor.admiralty/...` without `--runtime-image`, Option C):**
   - `AppBootstrap.class` is linked into `runtime/lib/modules`, so `CodeSource.getLocation()` returns **`jrt:/com.kor.admiralty`**.
   - `Path.of(URI.create("jrt:/com.kor.admiralty"))` returns a `JrtPath` on the `jrt:` virtual filesystem. `GameData.hasDataDirectoryMarker(candidateExecutableDirectory)` probes `jrt:/com.kor.admiralty/ships.csv` (always `false`), causing `AppBootstrap.resolveDataDirectory()` to fall through to `workingDirectory` (which for GUI double-click launches is often `/`, `C:\Windows\System32`, or `$HOME`, failing startup with missing **GameData**).

### 5.3 `--app-content` vs. `--resource-dir` vs. `--input` for Shipping Bundled **GameData**

- **`--resource-dir`** (<https://docs.oracle.com/en/java/javase/25/jpackage/override-jpackage-resources.html>): Overrides `jpackage`'s internal installer templates and icons (`main.wxs`, `Info.plist`, `control`, `.spec`, `.desktop`, `.ico`/`.icns`/`.png`, post-image scripts). It does **not** place runtime data files like `ships.csv` into the application image.
- **`--app-content`** (<https://docs.oracle.com/en/java/javase/25/docs/specs/man/jpackage.html>, destination details verified in OpenJDK CSR <https://bugs.openjdk.org/browse/JDK-8390349>): Copies files into **platform-divergent locations** in JDK 25:
  - Windows: `<app-image>/` (root, beside `.exe`)
  - Linux: `<app-image>/lib/` (beside `lib/app/`)
  - macOS: `<app-image>/Contents/` (**Critical caveat:** placing arbitrary files directly in `Contents/` creates an invalid macOS bundle that can fail code signing and notarization; on macOS you must wrap files in a `Resources/` folder so they land in `Contents/Resources/` — JDK 28's CSR `JDK-8390349` adds `--app-resources` to fix this, which does not exist in JDK 25).
- **Recommended approach for JDK 25:** Place seed **GameData** (`*.csv` + `hashes.md5`) inside `--input` under a `data/` subdirectory (`stageJpackageInput`). `jpackage` copies the entire `--input` directory uniformly into `$APPDIR` on **all three platforms** (`<root>/app/data`, `Contents/app/data`, `/opt/<app>/lib/app/data`), without violating macOS bundle structure, and pass `--java-options -Daso.bundled.data.dir=$APPDIR/data` so `AppBootstrap` always finds bundled seed **GameData** reliably regardless of OS or modular/non-modular `CodeSource`.

### 5.4 ADR-0001 Conflict and Portable vs. Installed Resolution Design

> _Contradicts ADR-0001 (`docs/adr/0001-data-dir-beside-executable.md`, "Data directory is resolved beside the executable, with development fallbacks"), but worth reopening for installed native packages because:_

Installed packages on Windows (`C:\Program Files\...`), macOS (`/Applications/STO-ASO.app`), and Linux (`/opt/sto-aso/`) **cannot write beside the executable**:
- **OS filesystem permissions:** `Program Files` (without `--win-per-user-install`) and `/opt` are admin/root-owned and reject writes from normal user processes with `AccessDeniedException`.
- **macOS Gatekeeper & code signing:** Even when a user owns `/Applications/STO-ASO.app`, writing or modifying files inside `.app/Contents/` invalidates the bundle's code signature (and quarantined downloads may run read-only under App Translocation).
- **All three ASO persistence mechanisms currently write into the single `dataDirectory`:**
  1. `AdmiralsStore.loadOrCreate` / `save` (`src/com/kor/admiralty/io/AdmiralsStore.java:244-289`) writes `admirals.xml` via `AtomicFileReplacement`. When initial creation fails in a read-only directory, `loadOrCreate` logs a warning and continues with an in-memory **Admiral** — **silently losing user changes on exit** when `saveAndClose()` fails!
  2. `GameDataRefresh.refreshChangedFiles` (`src/com/kor/admiralty/io/GameDataRefresh.java:365-432`) creates `.gamedata-refresh-*` staging directories and replaces `*.csv` + `hashes.md5` directly inside `dataDirectory` — failing every refresh with `FailureCategory.INSTALLATION` in a read-only install directory.
  3. `ShipArtworkArchive.save` / `quarantine` (`src/com/kor/admiralty/ui/artwork/ShipArtworkArchive.java:189-243`) writes `ship-artwork-v2.zip` (the **Icon Cache**) into `dataDirectory` — disabling caching on every launch if unwritable.

#### Clean Resolution Pattern (Preserving Portable Mode + ADR-0001 While Supporting Installers)

Because ADR-0001 isolated the entire rule inside **`AppBootstrap`** (`docs/adr/0001-data-dir-beside-executable.md`: *"Exactly one module (`AppBootstrap`) knows the rule; everything else receives a `Path`"*), ASO can support both portable and installed deployments cleanly without breaking `AppSession`, `GameData`, `GameDataRefresh`, `AdmiralsStore`, or `ShipArtwork`:

1. **Explicit override (highest precedence):** `-Daso.data.dir=<path>` (or `ASO_DATA_DIR` env var) — enables deterministic overrides for power users, multi-account setups, and automated tests.
2. **Portable mode (preserves ADR-0001):**
   - For thin-JAR launches (no `jpackage.app-path`): keep ADR-0001's `CodeSource` directory check (`ships.csv` beside the JAR).
   - For portable `jpackage --type app-image` ZIP/tar.gz distributions: ship a portable marker (e.g., an empty `portable.marker` or `data/ships.csv` beside `$ROOTDIR` / launcher root) so `AppBootstrap` detects portable mode and resolves the writable data directory beside the portable root (`$ROOTDIR/data` or `$ROOTDIR`).
3. **Installed mode (detected when `jpackage.app-path` is present and no portable marker exists):**
   - Resolve the OS-standard per-user writable data directory:
     - **Windows:** `%APPDATA%\STO-ASO` (or `%LOCALAPPDATA%\STO-ASO` — note `%LOCALAPPDATA%` avoids roaming-profile sync of the **Icon Cache**; if keeping ASO's single-directory `AppSession` contract, `%LOCALAPPDATA%\STO-ASO` or `%APPDATA%\STO-ASO` works cleanly).
     - **macOS:** `~/Library/Application Support/STO-ASO`
     - **Linux:** `${XDG_DATA_HOME:-$HOME/.local/share}/sto-aso`
   - **First-run seeding of GameData:** On launch in installed mode, if the writable user data directory does not yet contain `ships.csv`, copy the immutable bundled seed **GameData** (`*.csv` and `hashes.md5`) from `-Daso.bundled.data.dir` (`$APPDIR/data`) into the user data directory (atomically / safely). Thereafter:
     - `GameData.load(userDataDir)` reads the user's coherent **GameData** set;
     - **GameData Refresh** atomically updates the user's copy without needing admin rights;
     - `AdmiralsStore` persists `admirals.xml` in `userDataDir` (surviving application upgrades and uninstalls!);
     - **Icon Cache** (`ship-artwork-v2.zip`) persists in `userDataDir`;
     - `ShipArtworkTool --data-directory <userDataDir>` and `GameDataValidator` work on the exact same directory layout.
   - *(Upgrade nuance to design during implementation: if a newly installed version of ASO ships newer bundled `data/` than an offline user's seeded copy, compare bundled vs. user `hashes.md5` mtime or app-version metadata, or let **GameData Refresh** update naturally when online.)*
4. **Development fallbacks (unchanged from ADR-0001):** CWD if it contains `ships.csv`, otherwise `CWD/data` if it contains `ships.csv`, otherwise CWD (to report normal missing **GameData** error).

---

## 6. Coexisting Headless CLIs (`ShipArtworkTool`, `GameDataValidator`, `ShipFilterDiagnostic`)

### 6.1 Audit of ASO's Three Headless Entry Points

| CLI Class | Main Signature | Bootstrap / Data-Dir Behavior | Desktop / Graphics Imports | Current Gradle Wiring (`build.gradle.kts`) |
| --- | --- | --- | --- | --- |
| `com.kor.admiralty.ui.artwork.ShipArtworkTool` (`src/com/kor/admiralty/ui/artwork/ShipArtworkTool.java`) | `public static void main(String[] args)` (exit codes `0`/`2`/`3`/`4`) | Requires explicit `--data-directory <dir>`; never uses `AppBootstrap`. | `java.awt.image.BufferedImage` (via `ShipArtwork` / `ArtworkComposition` / `ImageIO`); zero Swing windows or JavaFX. | `shipArtworkTool` (`JavaExec`), `shipArtworkToolScripts` (`CreateStartScripts`), `shipArtworkToolDistribution` (`Sync`). |
| `com.kor.admiralty.GameDataValidator` (`src/com/kor/admiralty/GameDataValidator.java`) | `public static void main(String[] args)` (exit codes `0`/`2`/`3`/`4`) | Requires `--icons-directory <dir>`; optional `--data-directory <dir>`, otherwise calls `AppBootstrap.forRuntime().loadGameData()`. | None (pure `java.nio.file` + `GameData`). | `validateGameData` (`JavaExec`). |
| `com.kor.admiralty.ui.ShipFilterDiagnostic` (`src/com/kor/admiralty/ui/ShipFilterDiagnostic.java`) | **Package-private** `static void main(String[] args)` (Java 25 JEP 512!) | Calls `AppBootstrap.forRuntime().loadGameData()`. | None (`ShipFilters` is headless). | Not yet registered as a Gradle task. |

**Why none of these CLIs will trigger JavaFX initialization:**
- JavaFX's toolkit (`PlatformImpl.startup`) only starts when `Application.launch(...)`, `Platform.startup(...)`, or a Swing/SWT FX embedder is called; and `sun.launcher.LauncherHelper` only invokes `FXHelper` when the main class extends `javafx.application.Application` (<https://github.com/openjdk/jdk/blob/master/src/java.base/share/classes/sun/launcher/LauncherHelper.java>).
- None of the three CLIs extends `Application` or touches `javafx.*`, so all three run 100% headlessly on CI servers without a display server (`DISPLAY`/Wayland/WindowServer) even when sharing the JavaFX-enabled `jlink` runtime image.
- Keep `-Djava.awt.headless=true` for `ShipArtworkTool` (which decodes/composes PNGs via `BufferedImage`/`Graphics2D`/`ImageIO`).
- **JEP 512 note on `ShipFilterDiagnostic`:** JDK 25 finalized JEP 512 (<https://openjdk.org/jeps/512>, JLS §12.1.4 <https://cr.openjdk.org/~gbierman/jep512/jep512-20250422/specs/compact-source-files-instance-main-methods-jls.html>), so JDK 25's `java` and `jpackage` launchers both invoke package-private `static void main(String[] args)`. (Making it `public` is optional, only useful if non-JDK-25 reflection harnesses inspect it.)

### 6.2 Exact Options for Running & Distributing the Headless CLIs

#### Option 1: `jpackage --add-launcher` (Shipped End-User / Operator Binaries Sharing One Runtime — **Recommended for Releases**)

`jpackage` supports multiple native launchers inside a single application bundle sharing the same `app/` JARs and `runtime/` image (<https://docs.oracle.com/en/java/javase/25/docs/specs/man/jpackage.html>, <https://docs.oracle.com/en/java/javase/25/jpackage/support-application-features.html>).

- Keep the primary GUI launcher (`STO-ASO`) **without** `--win-console` (Windows GUI subsystem — no console window flash when double-clicked), passing `--java-options --enable-native-access=javafx.graphics`.
- Add one `.properties` file per CLI via `--add-launcher`:

  **`ship-artwork-tool.properties`** (Windows adds `win-console=true`; omit `win-console` on Linux/macOS):
  ```properties
  main-class=com.kor.admiralty.ui.artwork.ShipArtworkTool
  java-options=-Djava.awt.headless=true
  win-console=true
  ```

  **`game-data-validator.properties`**:
  ```properties
  main-class=com.kor.admiralty.GameDataValidator
  java-options=-Djava.awt.headless=true -Daso.bundled.data.dir=$APPDIR/data
  win-console=true
  ```

  **`ship-filter-diagnostic.properties`**:
  ```properties
  main-class=com.kor.admiralty.ui.ShipFilterDiagnostic
  java-options=-Djava.awt.headless=true -Daso.bundled.data.dir=$APPDIR/data
  win-console=true
  ```

  Pass to `jpackage`:
  ```text
  --add-launcher ship-artwork-tool=ship-artwork-tool.properties
  --add-launcher game-data-validator=game-data-validator.properties
  --add-launcher ship-filter-diagnostic=ship-filter-diagnostic.properties
  ```

**Critical behavioral details verified from JDK 25 `jpackage` docs:**
- **Windows console vs. GUI separation:** Omitting `--win-console` on the main `jpackage` command while setting `win-console=true` in each CLI's `.properties` file compiles `STO-ASO.exe` as a GUI executable and `ship-artwork-tool.exe`, `game-data-validator.exe`, `ship-filter-diagnostic.exe` as Windows **console subsystem** executables that attach to PowerShell/cmd `stdout`/`stderr` and return exact exit codes (`0`/`2`/`3`/`4`).
- **Avoid shortcut pollution:** Do **not** set `win-shortcut=true`, `win-menu=true`, or `linux-shortcut=true` in CLI launcher `.properties` files so end-user menus only display the GUI app.
- **`java-options` override behavior:** Setting `java-options` in an `--add-launcher` properties file overrides the main launcher's `--java-options`, which is advantageous here: CLIs get `-Djava.awt.headless=true` without needing `--enable-native-access=javafx.graphics`, while explicitly repeating `-Daso.bundled.data.dir=$APPDIR/data` for CLIs that call `AppBootstrap.forRuntime()`.
- **Platform binary paths:**
  - Windows: `<InstallDir>\ship-artwork-tool.exe`
  - Linux: `/opt/sto-aso/bin/ship-artwork-tool`
  - macOS: `/Applications/STO-ASO.app/Contents/MacOS/ship-artwork-tool` (add `-Dapple.awt.UIElement=true` alongside `-Djava.awt.headless=true` if needed to guarantee no macOS Dock bounce).
- **Disk overhead:** Each additional native launcher adds only a few hundred KB of launcher stub + `.cfg` file while reusing the single ~55–70 MiB `runtime/` image.

#### Option 2: Gradle `JavaExec` Tasks (Contributor & CI Iteration)

Keep `shipArtworkTool` and `validateGameData` in `build.gradle.kts` (and optionally add `shipFilterDiagnostic`). Keep `-Djava.awt.headless=true` on all three. They do not need `--enable-native-access=javafx.graphics` or JavaFX on `--module-path` unless `ShipArtworkTool` ever imports a `javafx.*` type (avoid doing so — keep `ShipArtwork` core/composition free of `javafx.*` imports so headless CLI execution never depends on JavaFX native libraries).

#### Option 3: Gradle `CreateStartScripts` + `Sync` Distribution (Existing `shipArtworkToolDistribution`)

`build.gradle.kts:149-168` already generates direct shell/batch start scripts (`shipArtworkToolScripts` + `shipArtworkToolDistribution`) specifically to preserve exact exit codes (`0`/`2`/`3`/`4`) for external scripts without Gradle's wrapper exit-code translation. This pattern continues to work cleanly on Gradle 9.7.1 alongside `jpackage` for CI/developer environments that already have JDK 25 installed (and can exclude `javafx-*` JARs from its `lib/` directory if the CLI classpath remains JavaFX-free).

---

## Summary of Primary Sources Cited

- OpenJFX 25 `module-info.java` & source (`openjdk/jfx`, `jfx25` and `master`):
  - <https://raw.githubusercontent.com/openjdk/jfx/jfx25/modules/javafx.base/src/main/java/module-info.java>
  - <https://raw.githubusercontent.com/openjdk/jfx/jfx25/modules/javafx.graphics/src/main/java/module-info.java>
  - <https://raw.githubusercontent.com/openjdk/jfx/jfx25/modules/javafx.controls/src/main/java/module-info.java>
  - <https://raw.githubusercontent.com/openjdk/jfx/jfx25/modules/javafx.swing/src/main/java/module-info.java>
  - <https://raw.githubusercontent.com/openjdk/jfx/master/modules/javafx.base/src/main/java/module-info.java>
  - <https://raw.githubusercontent.com/openjdk/jfx/master/modules/javafx.graphics/src/main/java/module-info.java>
  - <https://raw.githubusercontent.com/openjdk/jfx/jfx25/modules/javafx.graphics/src/main/java/com/sun/javafx/application/PlatformImpl.java>
  - <https://raw.githubusercontent.com/openjdk/jfx/jfx25/modules/javafx.graphics/src/main/java/com/sun/glass/utils/NativeLibLoader.java>
  - <https://raw.githubusercontent.com/openjdk/jfx/jfx25/LICENSE>
  - <https://raw.githubusercontent.com/openjdk/jfx/jfx25/ADDITIONAL_LICENSE_INFO>
  - <https://github.com/openjdk/jfx/commit/1d4599735cbd130ea6abf624f70961fe16d60edd>
  - <https://github.com/openjdk/jfx/blob/master/doc-files/release-notes-24.md>
- Gluon / OpenJFX Releases, Maven Central, and JDK Vendors:
  - <https://gluonhq.com/products/javafx/>
  - <https://gluonhq.com/products/javafx/openjfx-25-release-notes/>
  - <https://gluonhq.com/products/javafx/openjfx-26-release-notes/>
  - <https://gluonhq.com/news/2026-10-20-oct-2026-critical-patch-update/>
  - <https://gluonhq.com/news/javafx-26-is-now-available/>
  - <https://repo1.maven.org/maven2/org/openjfx/>
  - <https://repo1.maven.org/maven2/org/openjfx/javafx/25.0.5.1/javafx-25.0.5.1.pom>
  - <https://repo1.maven.org/maven2/org/openjfx/javafx-controls/25.0.5.1/javafx-controls-25.0.5.1.pom>
  - <https://repo.maven.apache.org/maven2/org/openjfx/javafx-controls/25.0.5.1/>
  - <https://www.oracle.com/java/technologies/downloads/javafx/>
  - <https://www.oracle.com/java/technologies/jvp-support-roadmap.html>
  - <https://adoptium.net/news/2025/09/eclipse-temurin-25-available/>
  - <https://adoptium.net/news/2025/08/eclipse-temurin-jdk24-JEP493-enabled>
  - <https://bell-sw.com/pages/supported-configurations/>
  - <https://docs.azul.com/core/tpls/october-2025/zulu25_jfx_tpl.html>
- OpenJDK / Oracle JDK 25 Docs, JEPs, Source, and Mailing Lists:
  - <https://docs.oracle.com/en/java/javase/25/docs/specs/man/jpackage.html>
  - <https://docs.oracle.com/en/java/javase/25/docs/specs/man/jlink.html>
  - <https://docs.oracle.com/en/java/javase/25/jpackage/packaging-overview.html>
  - <https://docs.oracle.com/en/java/javase/25/jpackage/basic-packaging.html>
  - <https://docs.oracle.com/en/java/javase/25/jpackage/support-application-features.html>
  - <https://docs.oracle.com/en/java/javase/25/jpackage/override-jpackage-resources.html>
  - <https://www.oracle.com/java/technologies/javase/25-relnote-issues.html>
  - <https://openjdk.org/jeps/472>
  - <https://openjdk.org/jeps/493>
  - <https://openjdk.org/jeps/512>
  - <https://openjdk.org/legal/gplv2+ce.html>
  - <https://raw.githubusercontent.com/openjdk/jdk/jdk25/src/jdk.jpackage/share/native/applauncher/AppLauncher.cpp>
  - <https://raw.githubusercontent.com/openjdk/jdk/jdk25/src/jdk.jpackage/share/native/applauncher/JvmLauncher.cpp>
  - <https://github.com/openjdk/jdk/blob/master/src/java.base/share/classes/sun/launcher/LauncherHelper.java>
  - <https://github.com/openjdk/jdk/pull/31016>
  - <https://bugs.openjdk.org/browse/JDK-8240844>
  - <https://bugs.openjdk.org/browse/JDK-8319457>
  - <https://bugs.openjdk.org/browse/JDK-8333576>
  - <https://bugs.openjdk.org/browse/JDK-8347535>
  - <https://bugs.openjdk.org/browse/JDK-8347744>
  - <https://bugs.openjdk.org/browse/JDK-8390349>
  - <https://mail.openjdk.org/pipermail/openjfx-dev/2025-November/057180.html>
  - <https://mail.openjdk.org/pipermail/openjfx-dev/2025-November/057216.html>
  - <https://mail.openjdk.org/archives/list/openjfx-dev@openjdk.org/message/5X2W7YOKTIKKGEJOYQ2T5VWFXAQRSKZH/>
  - <https://mail.openjdk.org/archives/list/core-libs-dev@openjdk.org/thread/6G4RSYLRPHTLD3MVRGG6HJFR3AAZCVR5/>
- Gradle 9 & Packaging Plugins:
  - <https://docs.gradle.org/current/userguide/component_metadata_rules.html>
  - <https://docs.gradle.org/current/userguide/java_library_plugin.html>
  - <https://docs.gradle.org/current/userguide/toolchains.html>
  - <https://docs.gradle.org/current/dsl/org.gradle.api.tasks.Exec.html>
  - <https://docs.gradle.org/current/dsl/org.gradle.api.tasks.JavaExec.html>
  - <https://plugins.gradle.org/plugin/org.openjfx.javafxplugin>
  - <https://github.com/openjfx/javafx-gradle-plugin/issues/179>
  - <https://github.com/openjfx/javafx-gradle-plugin/issues/181>
  - <https://github.com/openjfx/javafx-gradle-plugin/pull/151>
  - <https://github.com/openjfx/javafx-gradle-plugin/pull/182>
  - <https://plugins.gradle.org/plugin/org.beryx.jlink>
  - <https://github.com/beryx/badass-jlink-plugin/releases>
  - <https://github.com/beryx/badass-jlink-plugin/issues/315>
  - <https://plugins.gradle.org/plugin/org.beryx.runtime>
  - <https://github.com/beryx/badass-runtime-plugin/issues/155>
  - <https://github.com/beryx/badass-runtime-plugin/issues/161>
- Jakarta XML Binding 4.x & Third-Party Libraries:
  - <https://jakarta.ee/specifications/xml-binding/4.0/jakarta-xml-binding-spec-4.0.pdf>
  - <https://raw.githubusercontent.com/eclipse-ee4j/jaxb-api/master/api/src/main/java/module-info.java>
  - <https://github.com/eclipse-ee4j/jaxb-api/blob/master/api/src/main/java/jakarta/xml/bind/ModuleUtil.java>
  - <https://github.com/eclipse-ee4j/jaxb-ri/blob/master/jaxb-ri/runtime/impl/src/main/java/module-info.java>
  - <https://raw.githubusercontent.com/eclipse-ee4j/jaxb-ri/master/jaxb-ri/core/src/main/java/module-info.java>
  - <https://raw.githubusercontent.com/eclipse-ee4j/jaxb-ri/master/LICENSE.md>
  - <https://github.com/eclipse-ee4j/jaxb-ri/releases>
  - <https://issues.apache.org/jira/browse/CSV-292>
  - <https://repo1.maven.org/maven2/org/apache/commons/commons-csv/1.14.1/commons-csv-1.14.1.pom>
  - <https://repo1.maven.org/maven2/com/github/rjeschke/txtmark/0.13/txtmark-0.13.pom>
  - <https://fedoraproject.org/wiki/Licensing/GPL_Classpath_Exception>
- Repository Files Audited:
  - `build.gradle.kts`, `settings.gradle.kts`, `gradle/wrapper/gradle-wrapper.properties`, `LICENSE`, `GLOSSARY.md`
  - `docs/adr/0001-data-dir-beside-executable.md`, `docs/adr/0002-gradle-kotlin-dsl-build.md`
  - `src/com/kor/admiralty/AppBootstrap.java`, `src/com/kor/admiralty/AppSession.java`, `src/com/kor/admiralty/GameDataValidator.java`
  - `src/com/kor/admiralty/beans/Admiral.java`, `src/com/kor/admiralty/beans/Admirals.java`
  - `src/com/kor/admiralty/io/AdmiralsStore.java`, `src/com/kor/admiralty/io/GameData.java`, `src/com/kor/admiralty/io/GameDataRefresh.java`
  - `src/com/kor/admiralty/ui/AdmiraltyConsole.java`, `src/com/kor/admiralty/ui/DesktopLaunch.java`, `src/com/kor/admiralty/ui/ShipFilterDiagnostic.java`
  - `src/com/kor/admiralty/ui/artwork/ShipArtwork.java`, `src/com/kor/admiralty/ui/artwork/ShipArtworkArchive.java`, `src/com/kor/admiralty/ui/artwork/ArtworkComposition.java`, `src/com/kor/admiralty/ui/artwork/ShipArtworkTool.java`
  - `test/com/kor/admiralty/ArchitectureTest.java`
