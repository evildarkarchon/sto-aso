import org.gradle.api.artifacts.CacheableRule
import org.gradle.api.artifacts.ComponentMetadataContext
import org.gradle.api.artifacts.ComponentMetadataRule
import org.gradle.api.model.ObjectFactory
import org.gradle.api.tasks.JavaExec
import org.gradle.api.tasks.Sync
import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.api.tasks.testing.Test
import org.gradle.api.tasks.wrapper.Wrapper
import org.gradle.jvm.application.tasks.CreateStartScripts
import org.gradle.nativeplatform.MachineArchitecture
import org.gradle.nativeplatform.OperatingSystemFamily
import java.io.File
import java.util.jar.Attributes
import java.util.jar.JarFile
import javax.inject.Inject

plugins {
    java
    id("org.openrewrite.rewrite") version "7.39.0"
}

group = "Admiralty"
version = "1.0.5-SNAPSHOT"

repositories {
    mavenCentral()
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

sourceSets {
    main {
        java {
            setSrcDirs(listOf("src"))
            include("com/**/*.java")
        }
        resources {
            setSrcDirs(listOf("src"))
            // The package tree owns application resources; ignored graph caches under src are development state.
            include("com/**")
            exclude("**/*.java", "**/graphify-out/**")
        }
    }
    test {
        java.setSrcDirs(listOf("test"))
        resources.setSrcDirs(listOf("test/resources"))
    }
    create("prototype") {
        java.setSrcDirs(listOf("prototype/src"))
        resources.setSrcDirs(listOf("prototype/resources"))
        compileClasspath += sourceSets.main.get().output
        runtimeClasspath += sourceSets.main.get().output
    }
}

/**
 * Throwaway OpenJFX 27 native-variant rule (ADR-0007 pattern) scoped to the
 * prototype configurations so the main Swing build stays unchanged.
 */
@CacheableRule
abstract class PrototypeJavaFxNativeVariantRule : ComponentMetadataRule {
    @get:Inject
    abstract val objects: ObjectFactory

    private data class Target(val os: String, val arch: String, val classifier: String)

    private val targets = listOf(
        Target(OperatingSystemFamily.WINDOWS, MachineArchitecture.X86_64, "win"),
        Target(OperatingSystemFamily.MACOS, MachineArchitecture.X86_64, "mac"),
        Target(OperatingSystemFamily.MACOS, MachineArchitecture.ARM64, "mac-aarch64"),
        Target(OperatingSystemFamily.LINUX, MachineArchitecture.X86_64, "linux"),
        Target(OperatingSystemFamily.LINUX, MachineArchitecture.ARM64, "linux-aarch64"),
    )

    override fun execute(context: ComponentMetadataContext) {
        val id = context.details.id
        for (base in listOf("compile", "runtime")) {
            for (target in targets) {
                context.details.maybeAddVariant("${target.classifier}-$base", base) {
                    attributes {
                        attribute(OperatingSystemFamily.OPERATING_SYSTEM_ATTRIBUTE, objects.named(target.os))
                        attribute(MachineArchitecture.ARCHITECTURE_ATTRIBUTE, objects.named(target.arch))
                    }
                    withFiles {
                        removeAllFiles()
                        addFile("${id.name}-${id.version}-${target.classifier}.jar")
                    }
                }
            }
        }
    }
}

val hostOsFamily: String = run {
    val os = System.getProperty("os.name").lowercase()
    when {
        os.contains("win") -> OperatingSystemFamily.WINDOWS
        os.contains("mac") || os.contains("darwin") -> OperatingSystemFamily.MACOS
        else -> OperatingSystemFamily.LINUX
    }
}

val hostArch: String = run {
    val arch = System.getProperty("os.arch").lowercase()
    when {
        arch == "aarch64" || arch == "arm64" -> MachineArchitecture.ARM64
        else -> MachineArchitecture.X86_64
    }
}

configurations.named("prototypeImplementation") {
    extendsFrom(configurations.implementation.get())
}

listOf("prototypeCompileClasspath", "prototypeRuntimeClasspath").forEach { configName ->
    configurations.named(configName) {
        attributes {
            attribute(OperatingSystemFamily.OPERATING_SYSTEM_ATTRIBUTE, objects.named(hostOsFamily))
            attribute(MachineArchitecture.ARCHITECTURE_ATTRIBUTE, objects.named(hostArch))
        }
    }
}

dependencies {
    components {
        listOf("javafx-base", "javafx-graphics", "javafx-controls").forEach { artifact ->
            withModule<PrototypeJavaFxNativeVariantRule>("org.openjfx:$artifact")
        }
    }

    implementation("jakarta.xml.bind:jakarta.xml.bind-api:2.3.3")
    implementation("org.glassfish.jaxb:jaxb-runtime:2.3.9")
    implementation("org.apache.commons:commons-csv:1.3")
    implementation("org.swinglabs.swingx:swingx-all:1.6.4")
    implementation("com.github.rjeschke:txtmark:0.13")

    constraints {
        implementation("commons-codec:commons-codec:1.17.2")
    }

    "prototypeImplementation"("org.openjfx:javafx-controls:27.0.1.1")
    "prototypeImplementation"("io.github.mkpaz:atlantafx-base:3.0.0")
    "prototypeImplementation"("io.github.mkpaz:atlantafx-decorations:3.0.0")
    "prototypeImplementation"("org.commonmark:commonmark:0.33.0")

    testImplementation("org.junit.jupiter:junit-jupiter:5.12.2")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.12.2")

    rewrite("org.openrewrite.recipe:rewrite-migrate-java:3.42.1")
}

rewrite {
    activeRecipe("org.openrewrite.java.migrate.UpgradeToJava25")
    setExportDatatables(true)
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 25
}

tasks.jar {
    manifest {
        attributes[Attributes.Name.MAIN_CLASS.toString()] = "com.kor.admiralty.ui.AdmiraltyConsole"
    }
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    // Tests read external GameData and inspect source text, even when compiled classes are unchanged.
    inputs.files(fileTree("data") { include("*.csv", "hashes.md5") })
        .withPropertyName("bundledGameData")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.files(sourceSets.main.get().allJava)
        .withPropertyName("architectureSources")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    javaLauncher = javaToolchains.launcherFor {
        languageVersion = JavaLanguageVersion.of(25)
    }
    systemProperty("java.awt.headless", "true")
    workingDir = rootProject.projectDir
    classpath = sourceSets.test.get().runtimeClasspath
}

val visualBaselineDataDirectory = layout.buildDirectory.dir("visual-baseline-data")

tasks.register<JavaExec>("shipFilterVisualBaseline") {
    group = "verification"
    description = "Runs a Ship Filter visual-baseline or native interaction mode."
    dependsOn(tasks.testClasses)
    javaLauncher = javaToolchains.launcherFor {
        languageVersion = JavaLanguageVersion.of(25)
    }
    mainClass = "com.kor.admiralty.ui.ShipFilterVisualBaseline"
    classpath = sourceSets.test.get().runtimeClasspath
    systemProperty("java.awt.headless", "false")
    systemProperty(
        "admiralty.visualBaselineDataDirectory",
        visualBaselineDataDirectory.get().asFile.absolutePath)
    workingDir = rootProject.projectDir
}

tasks.register<JavaExec>("shipArtworkCompositionBaseline") {
    group = "verification"
    description = "Captures Ship Artwork composition baselines beneath build/ship-artwork-composition."
    dependsOn(tasks.testClasses)
    javaLauncher = javaToolchains.launcherFor {
        languageVersion = JavaLanguageVersion.of(25)
    }
    mainClass = "com.kor.admiralty.ui.resources.ShipArtworkBaseline"
    classpath = sourceSets.test.get().runtimeClasspath
    systemProperty("java.awt.headless", "true")
    workingDir = rootProject.projectDir
    args(layout.buildDirectory.dir("ship-artwork-composition").get().asFile.absolutePath)
}

tasks.register<JavaExec>("shipArtworkVisualBaseline") {
    group = "verification"
    description = "Captures headless Ship Artwork surfaces; defaults to build/ship-artwork-views."
    dependsOn(tasks.testClasses)
    javaLauncher = javaToolchains.launcherFor {
        languageVersion = JavaLanguageVersion.of(25)
    }
    mainClass = "com.kor.admiralty.ui.ShipArtworkVisualBaseline"
    classpath = sourceSets.test.get().runtimeClasspath
    systemProperty("java.awt.headless", "true")
    workingDir = rootProject.projectDir
}

tasks.register<JavaExec>("shipArtworkTool") {
    group = "verification"
    description = "Runs explicitly targeted Ship Artwork inspect, migrate, verify, or cleanup. Pass --args."
    dependsOn(tasks.classes)
    javaLauncher = javaToolchains.launcherFor {
        languageVersion = JavaLanguageVersion.of(25)
    }
    mainClass = "com.kor.admiralty.ui.artwork.ShipArtworkTool"
    classpath = sourceSets.main.get().runtimeClasspath
    systemProperty("java.awt.headless", "true")
    workingDir = rootProject.projectDir
    // The task supplies no target itself; every invocation must name its data directory.
}

tasks.register<JavaExec>("validateGameData") {
    group = "verification"
    description = "Validates canonical GameData against an explicit Ship image directory. Pass --args."
    dependsOn(tasks.classes)
    javaLauncher = javaToolchains.launcherFor {
        languageVersion = JavaLanguageVersion.of(25)
    }
    mainClass = "com.kor.admiralty.GameDataValidator"
    classpath = sourceSets.main.get().runtimeClasspath
    systemProperty("java.awt.headless", "true")
    workingDir = rootProject.projectDir
    // The task supplies no target itself; every invocation must pass --icons-directory via --args.
}

val shipArtworkToolScripts = tasks.register<CreateStartScripts>("shipArtworkToolScripts") {
    description = "Generates direct Ship Artwork tool launchers that preserve its exit statuses."
    dependsOn(tasks.jar)
    applicationName = "ship-artwork-tool"
    mainClass = "com.kor.admiralty.ui.artwork.ShipArtworkTool"
    classpath = files(tasks.jar.flatMap { it.archiveFile }, configurations.runtimeClasspath)
    defaultJvmOpts = listOf("-Djava.awt.headless=true")
    outputDir = layout.buildDirectory.dir("tmp/ship-artwork-tool-scripts").get().asFile
}

tasks.register<Sync>("shipArtworkToolDistribution") {
    group = "distribution"
    description = "Assembles a direct Ship Artwork tool launcher for scripts needing exact exit codes."
    dependsOn(shipArtworkToolScripts, tasks.jar)
    from(shipArtworkToolScripts) { into("bin") }
    from(tasks.jar) { into("lib") }
    from(configurations.runtimeClasspath) { into("lib") }
    into(layout.buildDirectory.dir("ship-artwork-tool"))
}

val verifyThinJar = tasks.register("verifyThinJar") {
    group = "verification"
    description = "Verifies the Admiralty JAR manifest, resources, and thin artifact boundary."
    dependsOn(tasks.jar)

    val archiveFile = tasks.jar.flatMap { it.archiveFile }
    val intendedResources = fileTree("src/com") {
        exclude("**/*.java", "**/graphify-out/**")
    }
    inputs.file(archiveFile)
    inputs.files(intendedResources)

    doLast {
        val expectedMainClass = "com.kor.admiralty.ui.AdmiraltyConsole"
        val expectedResources = intendedResources.files
            .map { it.relativeTo(file("src")).invariantSeparatorsPath }
            .toSet()

        JarFile(archiveFile.get().asFile).use { archive ->
            val mainClass = archive.manifest.mainAttributes.getValue(Attributes.Name.MAIN_CLASS)
            check(mainClass == expectedMainClass) {
                "Expected Main-Class $expectedMainClass but found ${mainClass ?: "no value"}."
            }

            val entries = archive.entries().asSequence()
                .filterNot { it.isDirectory }
                .map { it.name }
                .toSet()
            val packagedResources = entries
                .filter { it.startsWith("com/") && !it.endsWith(".class") }
                .toSet()
            val applicationClasses = entries
                .filter { it.endsWith(".class") }
                .toSet()

            check(packagedResources == expectedResources) {
                "Packaged resources differ from src/com: missing=${expectedResources - packagedResources}, " +
                        "unexpected=${packagedResources - expectedResources}."
            }
            check(entries.none { it.contains("graphify-out/") }) {
                "The JAR contains generated graph cache content."
            }
            check(entries.none { it.startsWith("data/") || it.startsWith("gamedata/") }) {
                "The JAR contains external GameData or test GameData fixtures."
            }
            check(entries.none { it.endsWith(".jar") }) {
                "The JAR contains nested dependency archives."
            }
            check(applicationClasses.all { it.startsWith("com/kor/admiralty/") }) {
                "The JAR contains classes outside the Admiralty application package."
            }
            val unexpectedPayload = entries - expectedResources - applicationClasses - "META-INF/MANIFEST.MF"
            check(unexpectedPayload.isEmpty()) {
                "The JAR contains unexpected payload files: $unexpectedPayload."
            }
        }

        check(!file("src/META-INF/MANIFEST.MF").exists()) {
            "The obsolete source manifest still exists; Gradle must own the JAR manifest directly."
        }
    }
}

val explodedBootstrapDirectory = layout.buildDirectory.dir("tmp/exploded-bootstrap")
val packagedBootstrapDirectory = layout.buildDirectory.dir("tmp/packaged-bootstrap")

val prepareExplodedBootstrap = tasks.register<Sync>("prepareExplodedBootstrap") {
    from("data") {
        include("*.csv", "hashes.md5")
    }
    into(explodedBootstrapDirectory)
    outputs.upToDateWhen { false }
}

val preparePackagedBootstrap = tasks.register<Sync>("preparePackagedBootstrap") {
    dependsOn(tasks.jar)
    from(tasks.jar.flatMap { it.archiveFile })
    from("data") {
        include("*.csv", "hashes.md5")
    }
    into(packagedBootstrapDirectory)
    outputs.upToDateWhen { false }
}

val verifyExplodedBootstrap = tasks.register<JavaExec>("verifyExplodedBootstrap") {
    group = "verification"
    description = "Verifies exploded Gradle classes retain the working-directory GameData fallback."
    dependsOn(prepareExplodedBootstrap, tasks.testClasses)
    javaLauncher = javaToolchains.launcherFor {
        languageVersion = JavaLanguageVersion.of(25)
    }
    mainClass = "com.kor.admiralty.ui.BuildArtifactBootstrapProbe"
    classpath = sourceSets.test.get().runtimeClasspath
    systemProperty("java.awt.headless", "true")
    workingDir = explodedBootstrapDirectory.get().asFile
    args(
        sourceSets.main.get().output.classesDirs.singleFile.absolutePath,
        explodedBootstrapDirectory.get().asFile.absolutePath)
}

val verifyPackagedBootstrap = tasks.register<JavaExec>("verifyPackagedBootstrap") {
    group = "verification"
    description = "Verifies the packaged JAR resolves executable-adjacent external GameData."
    dependsOn(preparePackagedBootstrap, tasks.testClasses)
    javaLauncher = javaToolchains.launcherFor {
        languageVersion = JavaLanguageVersion.of(25)
    }
    mainClass = "com.kor.admiralty.ui.BuildArtifactBootstrapProbe"
    systemProperty("java.awt.headless", "true")
    workingDir = rootProject.projectDir

    doFirst {
        val installationDirectory = packagedBootstrapDirectory.get().asFile
        val packagedJar = installationDirectory.resolve(tasks.jar.get().archiveFileName.get())
        // Dependencies stay external: the probe classpath supplies them without changing the thin JAR.
        classpath = files(sourceSets.test.get().output, packagedJar, configurations.runtimeClasspath)
        setArgs(listOf(installationDirectory.absolutePath, installationDirectory.absolutePath))
    }
}

tasks.check {
    dependsOn(verifyThinJar, verifyExplodedBootstrap, verifyPackagedBootstrap)
}

tasks.register<JavaExec>("runFluentPrototype") {
    group = "application"
    description = "Launches the throwaway JavaFX 27 + AtlantaFX 3.0.0 Fluent UI prototype (Wayfinder #112)."
    dependsOn(tasks.named("prototypeClasses"))
    javaLauncher = javaToolchains.launcherFor {
        languageVersion = JavaLanguageVersion.of(25)
    }
    mainClass = "com.kor.admiralty.ui.prototype.FluentPrototypeApp"
    workingDir = rootProject.projectDir
    doFirst {
        val fullRuntime = sourceSets.named("prototype").get().runtimeClasspath.files
        val fxModules = fullRuntime.filter { it.name.startsWith("javafx-") && it.name.endsWith(".jar") }
        val appClasspath = fullRuntime.filterNot { it in fxModules }
        classpath = files(appClasspath)
        jvmArgs(
            "--module-path", fxModules.joinToString(File.pathSeparator) { it.absolutePath },
            "--add-modules", "javafx.controls",
            "--enable-native-access=javafx.graphics"
        )
    }
}

tasks.register<JavaExec>("captureFluentPrototypePreviews") {
    group = "verification"
    description = "Renders headless screenshots of the Fluent UI prototype variants into build/prototype-previews."
    dependsOn(tasks.named("prototypeClasses"))
    javaLauncher = javaToolchains.launcherFor {
        languageVersion = JavaLanguageVersion.of(25)
    }
    mainClass = "com.kor.admiralty.ui.prototype.FluentPrototypeApp"
    workingDir = rootProject.projectDir
    args("--capture-previews", layout.buildDirectory.dir("prototype-previews").get().asFile.absolutePath)
    doFirst {
        val fullRuntime = sourceSets.named("prototype").get().runtimeClasspath.files
        val fxModules = fullRuntime.filter { it.name.startsWith("javafx-") && it.name.endsWith(".jar") }
        val appClasspath = fullRuntime.filterNot { it in fxModules }
        classpath = files(appClasspath)
        jvmArgs(
            "--module-path", fxModules.joinToString(File.pathSeparator) { it.absolutePath },
            "--add-modules", "javafx.controls",
            "--enable-native-access=javafx.graphics",
            "-Dglass.platform=headless",
            "-Dprism.order=sw"
        )
    }
}

tasks.wrapper {
    gradleVersion = "9.7.1"
    distributionType = Wrapper.DistributionType.BIN
    distributionSha256Sum = "acd53f1edaf02f1a8ff99879f8a34b302661a057d9b063ae9e35b552f804d20a"
}
