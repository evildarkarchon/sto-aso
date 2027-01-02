import org.gradle.api.artifacts.CacheableRule
import org.gradle.api.artifacts.ComponentMetadataContext
import org.gradle.api.artifacts.ComponentMetadataRule
import org.gradle.api.file.FileCollection
import org.gradle.api.model.ObjectFactory
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.JavaExec
import org.gradle.api.tasks.Sync
import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.api.tasks.testing.Test
import org.gradle.api.tasks.wrapper.Wrapper
import org.gradle.jvm.application.tasks.CreateStartScripts
import org.gradle.nativeplatform.MachineArchitecture
import org.gradle.nativeplatform.OperatingSystemFamily
import org.gradle.process.CommandLineArgumentProvider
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
}

/**
 * Resolves host-platform Maven Central OpenJFX 27 modular JARs while dropping the
 * 306-byte empty classifier-less stub JARs (ADR-0005, ADR-0007).
 */
@CacheableRule
abstract class JavaFxNativeVariantRule : ComponentMetadataRule {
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

/**
 * Places resolved OpenJFX modular JARs onto --module-path with JEP 472 native access
 * in a Gradle 9 configuration-cache-safe provider (ADR-0005).
 */
class JavaFxModulePathArgumentProvider(
    @get:InputFiles
    @get:Classpath
    val modulePath: FileCollection,
) : CommandLineArgumentProvider {
    override fun asArguments(): Iterable<String> {
        val jars = modulePath.files.sortedBy { it.name }
        if (jars.isEmpty()) {
            return emptyList()
        }
        return listOf(
            "--module-path",
            jars.joinToString(File.pathSeparator) { it.absolutePath },
            "--add-modules",
            "javafx.controls",
            "--enable-native-access=javafx.graphics",
        )
    }
}

val hostOsFamily: String = run {
    val os = providers.systemProperty("os.name").orElse("").get().lowercase()
    when {
        os.contains("win") -> OperatingSystemFamily.WINDOWS
        os.contains("mac") || os.contains("darwin") -> OperatingSystemFamily.MACOS
        else -> OperatingSystemFamily.LINUX
    }
}

val hostArch: String = run {
    val arch = providers.systemProperty("os.arch").orElse("").get().lowercase()
    when {
        arch == "aarch64" || arch == "arm64" -> MachineArchitecture.ARM64
        else -> MachineArchitecture.X86_64
    }
}

listOf("compileClasspath", "runtimeClasspath", "testCompileClasspath", "testRuntimeClasspath").forEach { configName ->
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
            withModule<JavaFxNativeVariantRule>("org.openjfx:$artifact")
        }
    }

    implementation("org.openjfx:javafx-controls:27.0.1.1")
    implementation("io.github.mkpaz:atlantafx-base:3.0.0")
    implementation("io.github.mkpaz:atlantafx-decorations:3.0.0")
    implementation("org.commonmark:commonmark:0.33.0")
    implementation("jakarta.xml.bind:jakarta.xml.bind-api:4.0.6")
    runtimeOnly("org.glassfish.jaxb:jaxb-runtime:4.0.10")
    implementation("org.apache.commons:commons-csv:1.14.1")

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

val mainFxModules: FileCollection = configurations.runtimeClasspath.get()
    .filter { it.name.startsWith("javafx-") && it.name.endsWith(".jar") }
val mainAppRuntimeDependencies: FileCollection = configurations.runtimeClasspath.get()
    .filter { !(it.name.startsWith("javafx-") && it.name.endsWith(".jar")) }
val testFxModules: FileCollection = configurations.testRuntimeClasspath.get()
    .filter { it.name.startsWith("javafx-") && it.name.endsWith(".jar") }
val testAppRuntimeClasspath: FileCollection = sourceSets.test.get().runtimeClasspath
    .filter { !(it.name.startsWith("javafx-") && it.name.endsWith(".jar")) }

val includeTagsProperty = providers.systemProperty("includeTags")
val excludeTagsProperty = providers.systemProperty("excludeTags")

tasks.withType<Test>().configureEach {
    useJUnitPlatform {
        includeTagsProperty.orNull
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.takeIf { it.isNotEmpty() }
            ?.let { includeTags(*it.toTypedArray()) }
        excludeTagsProperty.orNull
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.takeIf { it.isNotEmpty() }
            ?.let { excludeTags(*it.toTypedArray()) }
    }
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
    systemProperty("glass.platform", "headless")
    systemProperty("prism.order", "sw")
    workingDir = rootProject.projectDir
    classpath = testAppRuntimeClasspath
    jvmArgumentProviders.add(JavaFxModulePathArgumentProvider(testFxModules))
}

tasks.register<JavaExec>("shipArtworkCompositionBaseline") {
    group = "verification"
    description = "Captures Ship Artwork composition baselines beneath build/ship-artwork-composition."
    dependsOn(tasks.testClasses)
    javaLauncher = javaToolchains.launcherFor {
        languageVersion = JavaLanguageVersion.of(25)
    }
    mainClass = "com.kor.admiralty.ui.resources.ShipArtworkBaseline"
    classpath = testAppRuntimeClasspath
    systemProperty("java.awt.headless", "true")
    workingDir = rootProject.projectDir
    args(layout.buildDirectory.dir("ship-artwork-composition").get().asFile.absolutePath)
}

tasks.register<JavaExec>("shipArtworkTool") {
    group = "verification"
    description = "Runs explicitly targeted Ship Artwork inspect, migrate, verify, or cleanup. Pass --args."
    dependsOn(tasks.classes)
    javaLauncher = javaToolchains.launcherFor {
        languageVersion = JavaLanguageVersion.of(25)
    }
    mainClass = "com.kor.admiralty.ui.artwork.ShipArtworkTool"
    classpath = files(sourceSets.main.get().output, mainAppRuntimeDependencies)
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
    classpath = files(sourceSets.main.get().output, mainAppRuntimeDependencies)
    systemProperty("java.awt.headless", "true")
    workingDir = rootProject.projectDir
    // The task supplies no target itself; every invocation must pass --icons-directory via --args.
}

tasks.register<JavaExec>("shipFilterDiagnostic") {
    group = "verification"
    description = "Runs the headless Ship Filter diagnostic against resolved GameData."
    dependsOn(tasks.classes)
    javaLauncher = javaToolchains.launcherFor {
        languageVersion = JavaLanguageVersion.of(25)
    }
    mainClass = "com.kor.admiralty.ui.ShipFilterDiagnostic"
    classpath = files(sourceSets.main.get().output, mainAppRuntimeDependencies)
    systemProperty("java.awt.headless", "true")
    workingDir = rootProject.projectDir
}

val shipArtworkToolScripts = tasks.register<CreateStartScripts>("shipArtworkToolScripts") {
    description = "Generates direct Ship Artwork tool launchers that preserve its exit statuses."
    dependsOn(tasks.jar)
    applicationName = "ship-artwork-tool"
    mainClass = "com.kor.admiralty.ui.artwork.ShipArtworkTool"
    classpath = files(tasks.jar.flatMap { it.archiveFile }, mainAppRuntimeDependencies)
    defaultJvmOpts = listOf("-Djava.awt.headless=true")
    outputDir = layout.buildDirectory.dir("tmp/ship-artwork-tool-scripts").get().asFile
}

tasks.register<Sync>("shipArtworkToolDistribution") {
    group = "distribution"
    description = "Assembles a direct Ship Artwork tool launcher for scripts needing exact exit codes."
    dependsOn(shipArtworkToolScripts, tasks.jar)
    from(shipArtworkToolScripts) { into("bin") }
    from(tasks.jar) { into("lib") }
    from(mainAppRuntimeDependencies) { into("lib") }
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
    val srcDirectory = layout.projectDirectory.dir("src").asFile
    val obsoleteSourceManifest = layout.projectDirectory.file("src/META-INF/MANIFEST.MF").asFile
    inputs.file(archiveFile)
    inputs.files(intendedResources)

    doLast {
        val expectedMainClass = "com.kor.admiralty.ui.AdmiraltyConsole"
        val expectedResources = intendedResources.files
            .map { it.relativeTo(srcDirectory).invariantSeparatorsPath }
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

        check(!obsoleteSourceManifest.exists()) {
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
    classpath = testAppRuntimeClasspath
    jvmArgumentProviders.add(JavaFxModulePathArgumentProvider(testFxModules))
    systemProperty("java.awt.headless", "true")
    systemProperty("glass.platform", "headless")
    systemProperty("prism.order", "sw")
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
    val installationDirectory = packagedBootstrapDirectory.get().asFile
    val packagedJar = packagedBootstrapDirectory.zip(tasks.jar.flatMap { it.archiveFileName }) { dir, jarName ->
        dir.file(jarName)
    }
    // Dependencies stay external: the probe classpath supplies non-FX JARs and --module-path supplies OpenJFX.
    classpath = files(sourceSets.test.get().output, packagedJar, mainAppRuntimeDependencies)
    jvmArgumentProviders.add(JavaFxModulePathArgumentProvider(mainFxModules))
    systemProperty("java.awt.headless", "true")
    systemProperty("glass.platform", "headless")
    systemProperty("prism.order", "sw")
    workingDir = rootProject.projectDir
    args(installationDirectory.absolutePath, installationDirectory.absolutePath)
}

tasks.check {
    dependsOn(verifyThinJar, verifyExplodedBootstrap, verifyPackagedBootstrap)
}

tasks.wrapper {
    gradleVersion = "9.7.1"
    distributionType = Wrapper.DistributionType.BIN
    distributionSha256Sum = "acd53f1edaf02f1a8ff99879f8a34b302661a057d9b063ae9e35b552f804d20a"
}
