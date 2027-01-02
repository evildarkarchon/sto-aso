---
status: accepted
---

# Use Hybrid JPMS packaging and retain java.desktop in runtime and headless core seams

To ship ASO on JDK 25 LTS and OpenJFX 27 (`docs/adr/0004-javafx-27-fluent-ui-stack.md`) with `jlink`/`jpackage` while keeping third-party CSV parsing, Jakarta XML Binding 4.0, headless **Ship Artwork** tools, and package-private whitebox tests simple, ASO adopts **Hybrid JPMS** and explicitly retains **`java.desktop`** in both the custom runtime image and existing non-Swing code seams.

In Hybrid JPMS, `jlink` builds a modular runtime containing **JDK 25 + OpenJFX 27 JMODs** (`java.base`, `java.compiler`, `java.desktop`, `java.logging`, `java.net.http`, `java.xml`, `jdk.crypto.ec`, `javafx.controls`), while ASO's application JAR and third-party dependencies remain non-modular on the classpath (`jpackage --input`, no `module-info.java`) with `--enable-native-access=javafx.graphics` for JEP 472. Local Gradle dev and test runs place Maven Central `org.openjfx` JARs on `--module-path` with `--add-modules javafx.controls` and `--enable-native-access=javafx.graphics` while keeping ASO and its other dependencies on the classpath.

Because OpenJFX 27's `javafx.base` and `javafx.graphics` (as well as `org.glassfish.jaxb.runtime`) unconditionally declare `requires java.desktop;` — and OpenJFX rejected making `javafx.graphics`'s dependency static (`openjdk/jfx#1958`) — removing `java.desktop` imports from ASO cannot remove `java.desktop` (~12 MiB) from a JavaFX `jlink` image. ASO therefore keeps `java.beans.PropertyChangeSupport` in `Admiral`/`Admirals` and headless `BufferedImage`/`Graphics2D`/`javax.imageio.ImageIO` inside **Ship Artwork** core (`ArtworkComposition`, `ArtworkPng`, `ShipArtworkArchive`, `GithubArtwork`, `LegacyArtworkMigration`, `ShipArtworkTool`), retiring only Swing-specific types (`javax.swing.ImageIcon`, `SwingUtilities`) at the UI seam and never depending on `javafx.swing` (avoiding `jdk.unsupported.desktop`).

## Considered Options

- **Modular ASO (`module-info.java`) on external `--module-path`:** Adds compile-time JPMS encapsulation, but requires `opens com.kor.admiralty.io` and `com.kor.admiralty.enums` to `jakarta.xml.bind`, explicit service-provider module wiring (`org.glassfish.jaxb.runtime`, `org.eclipse.angus.activation`) now that JDK 25 `jpackage` omits `--bind-services` (`JDK-8345185`), automatic-module handling for `commons-csv:1.14.1` and its transitives (`commons-io`, `commons-codec`), and Gradle `--patch-module` whitebox configuration for package-private tests such as `ArchitectureTest` and `AppBootstrapTest`.
- **Fully `jlink`-linked modular app (`jpackage -m ...`):** Blocked by `jlink`'s refusal of automatic modules (`commons-csv`, `commons-io`, `commons-codec`) unless every non-modular dependency is replaced or synthetically patched, and turns `AppBootstrap`'s `CodeSource` into a `jrt:/` URI.
- **Eliminate `java.beans.PropertyChangeSupport` or `BufferedImage`/`ImageIO` from ASO:** Saves zero bytes in the `jlink` runtime because OpenJFX 27 still pulls `java.desktop`, while churning `ArchitectureTest`-locked `Admiral`/`Admirals` seams and complicating headless `ShipArtworkTool` execution without JavaFX toolkit initialization.
- **Replace Jakarta JAXB with JDK `java.xml` StAX to drop `java.compiler`:** Avoids 7 JAXB/activation JARs and `java.compiler`, but rewrites battle-tested `admirals.xml` marshalling/unmarshalling (`historical-compatibility-matrix.xml`) for modest runtime-size gain compared with upgrading to Jakarta XML Binding 4.0 (`jakarta.xml.bind-api:4.0.6` + `runtimeOnly jaxb-runtime:4.0.10`).

## Consequences

- JavaFX loads from named modules in the boot module layer with zero `"Unsupported JavaFX configuration"` warnings, native libraries load directly from the JMOD-linked runtime image without extracting to `~/.openjfx/cache/`, and no dummy non-`Application` launcher workaround is needed.
- `ArchitectureTest` remains ASO's primary package-seam enforcement mechanism in place of JPMS `exports`/`opens`, and package-private whitebox tests run on the classpath without `--patch-module`.
- Custom `jlink` runtime images must explicitly include `java.desktop`, `java.compiler` (for `org.glassfish.jaxb.core`), `java.logging`, `java.net.http`, `java.xml`, and `jdk.crypto.ec` (for GitHub HTTPS under JDK 25 without `--bind-services`), and must never include `javafx.swing`.
- The upcoming JavaFX **Ship Artwork** seam (reopening ADR-0003) keeps the headless `BufferedImage`/`ImageIO` composition and **Icon Cache** pipeline intact and swaps only the presentation adapter from Swing `ImageIcon`/`SwingUtilities` to JavaFX `Image`/`Platform.runLater`.
