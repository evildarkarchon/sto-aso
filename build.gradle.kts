import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.artifacts.CacheableRule
import org.gradle.api.artifacts.ComponentMetadataContext
import org.gradle.api.artifacts.ComponentMetadataRule
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.model.ObjectFactory
import org.gradle.api.provider.Property
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Exec
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.JavaExec
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.Sync
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.bundling.Zip
import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.api.tasks.testing.Test
import org.gradle.api.tasks.wrapper.Wrapper
import org.gradle.nativeplatform.MachineArchitecture
import org.gradle.nativeplatform.OperatingSystemFamily
import org.gradle.process.CommandLineArgumentProvider
import org.gradle.process.ExecOperations
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStreamReader
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.time.Duration
import java.util.HexFormat
import java.util.Properties
import java.util.jar.Attributes
import java.util.jar.JarFile
import java.util.zip.ZipFile
import javax.inject.Inject

plugins {
    java
}

group = "Admiralty"
val projectVersionString: String = version.toString()
val openJfxVersion = "27.0.1.1"
val appBundleName = "STO-ASO"

fun numericAppVersion(rawVersion: String): String {
    val stripped = rawVersion.substringBefore('-').substringBefore('+').trim()
    require(stripped.matches(Regex("\\d+(?:\\.\\d+){0,3}"))) {
        "Derived jpackage --app-version '$stripped' from '$rawVersion' must be strictly numeric."
    }
    return stripped
}

object PackagingFs {
    fun deleteDirectoryForcefully(directory: File) {
        if (!directory.exists()) {
            return
        }
        Files.walkFileTree(directory.toPath(), object : SimpleFileVisitor<Path>() {
            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                if (!Files.isSymbolicLink(file)) {
                    file.toFile().setWritable(true)
                }
                Files.deleteIfExists(file)
                return FileVisitResult.CONTINUE
            }

            override fun postVisitDirectory(dir: Path, exc: java.io.IOException?): FileVisitResult {
                if (exc != null) throw exc
                dir.toFile().setWritable(true)
                Files.deleteIfExists(dir)
                return FileVisitResult.CONTINUE
            }
        })
    }
}

val numericAppVersionString: String = numericAppVersion(projectVersionString)

data class OpenJfxJmodsSpec(
    val archiveFileName: String,
    val downloadUrl: String,
    val sha256: String,
)

/**
 * Generates deterministic classpath {@code version.properties} metadata so
 * {@code Strings.Version()} never returns {@code null} in exploded launches (ADR-0007).
 */
abstract class GenerateVersionPropertiesTask : DefaultTask() {
    @get:Input
    abstract val projectVersion: Property<String>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun generate() {
        val target = outputDir.file("com/kor/admiralty/ui/resources/version.properties").get().asFile
        target.parentFile.mkdirs()
        target.writeText("version=${projectVersion.get()}\n", StandardCharsets.UTF_8)
    }
}

/**
 * Downloads, verifies against pinned SHA-256 checksums, and extracts Gluon OpenJFX 27 JMODs
 * (GPLv2+CE) for {@code jlink} when no offline {@code -Pjavafx.jmods.dir} / {@code PATH_TO_FX_MODS}
 * override is supplied (ADR-0007).
 */
abstract class PrepareOpenJfxJmodsTask : DefaultTask() {
    @get:Input
    @get:Optional
    abstract val downloadUrl: Property<String>

    @get:Input
    @get:Optional
    abstract val expectedSha256: Property<String>

    @get:Input
    @get:Optional
    abstract val archiveFileName: Property<String>

    @get:Internal
    abstract val cacheDirectory: DirectoryProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun prepare() {
        val url = downloadUrl.orNull ?: throw GradleException(
            "No pinned Gluon OpenJFX JMOD archive is configured for this OS/architecture; " +
                    "supply -Pjavafx.jmods.dir=<dir> or PATH_TO_FX_MODS."
        )
        val sha256 = expectedSha256.get().lowercase()
        val fileName = archiveFileName.get()
        val cacheDir = cacheDirectory.get().asFile
        cacheDir.mkdirs()
        val cachedZip = cacheDir.resolve(fileName)

        if (!cachedZip.isFile || sha256Hex(cachedZip) != sha256) {
            if (cachedZip.exists()) {
                logger.lifecycle("Cached OpenJFX JMOD archive failed SHA-256 check; re-downloading {}", fileName)
                cachedZip.delete()
            }
            val tempZip = Files.createTempFile(cacheDir.toPath(), "openjfx-jmods-", ".zip.tmp").toFile()
            try {
                logger.lifecycle("Downloading Gluon OpenJFX JMODs from {}", url)
                val client = HttpClient.newBuilder()
                    .followRedirects(HttpClient.Redirect.NORMAL)
                    .connectTimeout(Duration.ofSeconds(30))
                    .build()
                val request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofMinutes(5))
                    .GET()
                    .build()
                val response = client.send(request, HttpResponse.BodyHandlers.ofFile(tempZip.toPath()))
                if (response.statusCode() != 200) {
                    throw GradleException(
                        "Failed to download OpenJFX JMODs from $url (HTTP ${response.statusCode()})."
                    )
                }
                val actualSha256 = sha256Hex(tempZip)
                if (actualSha256 != sha256) {
                    throw GradleException(
                        "SHA-256 mismatch for $fileName: expected $sha256 but got $actualSha256."
                    )
                }
                Files.move(
                    tempZip.toPath(),
                    cachedZip.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                )
            } finally {
                tempZip.delete()
            }
        }

        val targetDir = outputDir.get().asFile
        targetDir.deleteRecursively()
        targetDir.mkdirs()

        var extractedJmods = 0
        ZipFile(cachedZip).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (entry.isDirectory || !entry.name.endsWith(".jmod")) {
                    continue
                }
                val jmodName = entry.name.substringAfterLast('/')
                if (jmodName.isBlank() || jmodName.contains("..") || jmodName.contains('\\')) {
                    throw GradleException("Refusing suspicious JMOD zip entry: ${entry.name}")
                }
                val destination = targetDir.resolve(jmodName)
                zip.getInputStream(entry).use { input ->
                    destination.outputStream().use { output ->
                        input.copyTo(output)
                    }
                }
                extractedJmods++
            }
        }

        val controlsJmod = targetDir.resolve("javafx.controls.jmod")
        if (extractedJmods == 0 || !controlsJmod.isFile) {
            throw GradleException(
                "Extracted OpenJFX JMOD archive $fileName did not produce javafx.controls.jmod in $targetDir."
            )
        }
    }

    private fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return HexFormat.of().formatHex(digest.digest())
    }
}

/**
 * Generates the host-specific {@code jpackage --add-launcher} properties file for
 * {@code ship-artwork-tool} (ADR-0007).
 */
abstract class GenerateShipArtworkToolLauncherPropertiesTask : DefaultTask() {
    @get:Input
    abstract val osFamily: Property<String>

    @get:OutputFile
    abstract val outputFile: RegularFileProperty

    @TaskAction
    fun generate() {
        val lines = mutableListOf(
            "main-class=com.kor.admiralty.ui.artwork.ShipArtworkTool",
        )
        when (osFamily.get()) {
            OperatingSystemFamily.WINDOWS -> {
                lines.add("java-options=-Djava.awt.headless=true")
                lines.add("win-console=true")
            }
            OperatingSystemFamily.MACOS -> {
                lines.add("java-options=-Djava.awt.headless=true -Dapple.awt.UIElement=true")
            }
            else -> {
                lines.add("java-options=-Djava.awt.headless=true")
            }
        }
        val target = outputFile.get().asFile
        target.parentFile.mkdirs()
        target.writeText(lines.joinToString("\n", postfix = "\n"), StandardCharsets.UTF_8)
    }
}

/**
 * Configuration-cache-safe argument provider for JDK 25 {@code jlink} with JEP 493 support
 * (omitting absent {@code $JAVA_HOME/jmods} so platform modules link from the run-time image).
 */
class JlinkArgumentProvider(
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    val jfxJmodsFiles: FileCollection,
    @get:Input
    val jfxJmodsDirectoryPath: Provider<String>,
    @get:Input
    val jdkInstallationPath: Provider<String>,
    @get:OutputDirectory
    val runtimeOutputDir: DirectoryProperty,
) : CommandLineArgumentProvider {
    override fun asArguments(): Iterable<String> {
        val candidateDir = File(jfxJmodsDirectoryPath.get())
        val resolvedJfxDir = resolveJmodsDirectory(candidateDir)
        val jdkJmodsDir = File(jdkInstallationPath.get(), "jmods")
        val modulePath = if (jdkJmodsDir.isDirectory) {
            "${jdkJmodsDir.absolutePath}${File.pathSeparator}${resolvedJfxDir.absolutePath}"
        } else {
            // JEP 493 run-time image linking (e.g. Temurin 25 without $JAVA_HOME/jmods).
            resolvedJfxDir.absolutePath
        }
        return listOf(
            "--module-path", modulePath,
            "--add-modules",
            listOf(
                "java.base",
                "java.compiler",
                "java.desktop",
                "java.logging",
                "java.net.http",
                "java.xml",
                "jdk.crypto.ec",
                "javafx.controls",
            ).joinToString(","),
            "--strip-debug",
            "--no-header-files",
            "--no-man-pages",
            "--strip-native-commands",
            "--compress=zip-6",
            "--output", runtimeOutputDir.get().asFile.absolutePath,
        )
    }

    private fun resolveJmodsDirectory(candidate: File): File {
        if (File(candidate, "javafx.controls.jmod").isFile) {
            return candidate
        }
        val nested = candidate.listFiles()
            ?.filter { it.isDirectory && File(it, "javafx.controls.jmod").isFile }
            .orEmpty()
        if (nested.size == 1) {
            return nested.single()
        }
        throw GradleException(
            "OpenJFX JMODs directory '$candidate' does not contain javafx.controls.jmod."
        )
    }
}

/**
 * Configuration-cache-safe argument provider for JDK 25 {@code jpackage --type app-image}
 * (ADR-0006, ADR-0007).
 */
class JpackageAppImageArgumentProvider(
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    val inputDir: DirectoryProperty,
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    val runtimeDir: DirectoryProperty,
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    val iconFile: RegularFileProperty,
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    val shipArtworkToolProperties: RegularFileProperty,
    @get:Input
    val bundleName: Property<String>,
    @get:Input
    val mainJarName: Property<String>,
    @get:Input
    val numericAppVersion: Property<String>,
    @get:OutputDirectory
    val destDir: DirectoryProperty,
) : CommandLineArgumentProvider {
    override fun asArguments(): Iterable<String> = listOf(
        "--type", "app-image",
        "--name", bundleName.get(),
        "--app-version", numericAppVersion.get(),
        "--icon", iconFile.get().asFile.absolutePath,
        "--input", inputDir.get().asFile.absolutePath,
        "--main-jar", mainJarName.get(),
        "--main-class", "com.kor.admiralty.ui.AdmiraltyConsole",
        "--runtime-image", runtimeDir.get().asFile.absolutePath,
        "--java-options", "--enable-native-access=javafx.graphics",
        "--java-options", "-Daso.bundled.data.dir=\$APPDIR/data",
        "--java-options", "-Daso.bundled.icons.dir=\$APPDIR/icons",
        "--java-options", "-Daso.app.root=\$ROOTDIR",
        "--add-launcher", "ship-artwork-tool=${shipArtworkToolProperties.get().asFile.absolutePath}",
        "--dest", destDir.get().asFile.absolutePath,
    )
}

/**
 * Tier-2 opt-in verification of the packaged {@code STO-ASO} {@code app-image}:
 * exercises the real bundled {@code ship-artwork-tool} launcher (exit codes 0/2 + JSON),
 * parses {@code STO-ASO.cfg}, and runs {@code BuildArtifactBootstrapProbe} on the bundled
 * {@code jlink} runtime verifying atomic {@code $APPDIR/data} seeding, {@code .bundled-seed.md5},
 * non-null {@code Strings.Version()}, Headless Glass {@code forShip(GENERIC)}, and zero JEP 472
 * or unsupported-JavaFX warnings (ADR-0006, ADR-0007).
 */
abstract class VerifyAppImageTask : DefaultTask() {
    @get:Inject
    abstract val execOperations: ExecOperations

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val appImageDir: DirectoryProperty

    @get:InputFiles
    @get:Classpath
    abstract val testClassesDirs: ConfigurableFileCollection

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val hostJdkJavaLauncher: RegularFileProperty

    @get:Input
    abstract val osFamily: Property<String>

    @get:Input
    abstract val bundleName: Property<String>

    @get:Input
    abstract val expectedVersion: Property<String>

    @get:Input
    abstract val expectedNumericVersion: Property<String>

    @TaskAction
    fun verify() {
        val os = osFamily.get()
        val name = bundleName.get()
        val baseDir = appImageDir.get().asFile

        val rootDir: File
        val binDir: File
        val appDir: File
        val runtimeDir: File
        val runtimeJavaRelative: String
        val mainLauncher: File
        val artworkToolLauncher: File

        when (os) {
            OperatingSystemFamily.WINDOWS -> {
                rootDir = baseDir.resolve(name)
                binDir = rootDir
                appDir = rootDir.resolve("app")
                runtimeDir = rootDir.resolve("runtime")
                runtimeJavaRelative = "bin/java.exe"
                mainLauncher = binDir.resolve("$name.exe")
                artworkToolLauncher = binDir.resolve("ship-artwork-tool.exe")
            }
            OperatingSystemFamily.MACOS -> {
                rootDir = baseDir.resolve("$name.app")
                binDir = rootDir.resolve("Contents/MacOS")
                appDir = rootDir.resolve("Contents/app")
                runtimeDir = rootDir.resolve("Contents/runtime/Contents/Home")
                runtimeJavaRelative = "bin/java"
                mainLauncher = binDir.resolve(name)
                artworkToolLauncher = binDir.resolve("ship-artwork-tool")
            }
            else -> {
                rootDir = baseDir.resolve(name)
                binDir = rootDir.resolve("bin")
                appDir = rootDir.resolve("lib/app")
                runtimeDir = rootDir.resolve("lib/runtime")
                runtimeJavaRelative = "bin/java"
                mainLauncher = binDir.resolve(name)
                artworkToolLauncher = binDir.resolve("ship-artwork-tool")
            }
        }

        val mainCfg = appDir.resolve("$name.cfg")
        val artworkToolCfg = appDir.resolve("ship-artwork-tool.cfg")
        val bundledSeedDir = appDir.resolve("data")
        val bundledIconsDir = appDir.resolve("icons")
        val legalDir = runtimeDir.resolve("legal")
        val bundledRuntimeJava = runtimeDir.resolve(runtimeJavaRelative)

        check(mainLauncher.isFile) { "Missing main native launcher: $mainLauncher" }
        check(artworkToolLauncher.isFile) { "Missing ship-artwork-tool launcher: $artworkToolLauncher" }
        check(!bundledRuntimeJava.exists()) {
            "Bundled runtime must omit bin/java because jlink uses --strip-native-commands: $bundledRuntimeJava"
        }
        check(mainCfg.isFile) { "Missing main jpackage config: $mainCfg" }
        check(artworkToolCfg.isFile) { "Missing ship-artwork-tool jpackage config: $artworkToolCfg" }
        check(legalDir.isDirectory && !legalDir.list().isNullOrEmpty()) {
            "Bundled runtime must retain legal/ notices: $legalDir"
        }
        val expectedSeedFiles = listOf(
            "ships.csv", "renamed.csv", "traits.csv", "events.csv", "assignments.csv", "hashes.md5"
        )
        for (seedFile in expectedSeedFiles) {
            check(bundledSeedDir.resolve(seedFile).isFile) {
                "Missing bundled seed GameData file in \$APPDIR/data: $seedFile"
            }
        }
        check(bundledIconsDir.isDirectory) {
            "Missing bundled Ship icons directory in \$APPDIR/icons: $bundledIconsDir"
        }
        val bundledIconPngs = bundledIconsDir.listFiles { file -> file.isFile && file.name.endsWith(".png") }.orEmpty()
        check(bundledIconPngs.isNotEmpty() && bundledIconsDir.resolve("Advanced_Escort.png").isFile) {
            "Expected bundled Ship icon PNGs including Advanced_Escort.png in $bundledIconsDir, found ${bundledIconPngs.size}."
        }
        val leakedFxJars = appDir.listFiles()
            ?.filter { it.isFile && it.name.startsWith("javafx-") && it.name.endsWith(".jar") }
            .orEmpty()
        check(leakedFxJars.isEmpty()) {
            "OpenJFX JARs must be linked into runtime/ rather than placed in \$APPDIR: $leakedFxJars"
        }
        if (os == OperatingSystemFamily.WINDOWS) {
            val mainSubsystem = readWindowsPeSubsystem(mainLauncher)
            check(mainSubsystem == 2) {
                "Expected Windows GUI subsystem (2) for $mainLauncher (no --win-console) but got $mainSubsystem."
            }
            val cliSubsystem = readWindowsPeSubsystem(artworkToolLauncher)
            check(cliSubsystem == 3) {
                "Expected Windows CUI console subsystem (3) for $artworkToolLauncher but got $cliSubsystem."
            }
        }

        val scratchRoot = temporaryDir
        scratchRoot.deleteRecursively()
        scratchRoot.mkdirs()

        // Guard against Windows MAX_PATH (260) inside deeply nested workspaces/worktrees when invoking
        // jpackage's native C++ launcher, while running in place whenever paths fit comfortably.
        var shortPathCopyRoot: File? = null
        val executableArtworkTool: File = if (os == OperatingSystemFamily.WINDOWS
                && artworkToolCfg.absolutePath.length >= 248) {
            val tempBase = Files.createTempDirectory("sto-aso-verify-").toFile()
            shortPathCopyRoot = tempBase
            val copiedBundle = tempBase.resolve(name)
            copyDirectoryPreservingLinks(rootDir.toPath(), copiedBundle.toPath())
            copiedBundle.resolve("ship-artwork-tool.exe")
        } else {
            artworkToolLauncher
        }

        // Stage the temporary verification runtime under OS temp to stay well below Windows
        // MAX_PATH (260) inside jli.dll when workspaces/worktrees sit in deep directory trees.
        val probeRuntimeDir = Files.createTempDirectory("sto-aso-runtime-").toFile()
        try {
            // 1. Exercise real bundled ship-artwork-tool launcher: exit code 2 (missing --data-directory)
            val missingArgRun = runProcess(
                executable = executableArtworkTool.absolutePath,
                args = listOf("inspect", "--json"),
                workingDir = scratchRoot,
            )
            check(missingArgRun.exitCode == 2) {
                "Expected ship-artwork-tool without --data-directory to exit 2, got ${missingArgRun.exitCode}.\n" +
                        "stdout:\n${missingArgRun.stdout}\nstderr:\n${missingArgRun.stderr}"
            }
            check(missingArgRun.stdout.contains("\"status\":\"invalid-arguments\"")
                    && missingArgRun.stdout.contains("\"exitCode\":2")
                    && missingArgRun.stdout.contains("--data-directory")) {
                "Unexpected ship-artwork-tool invalid-arguments JSON output:\n${missingArgRun.stdout}"
            }
            assertNoJavaFxOrJep472Warnings("ship-artwork-tool (invalid args)", missingArgRun)

            // 2. Exercise real bundled ship-artwork-tool launcher: exit code 0 + valid JSON
            val artworkTempData = scratchRoot.resolve("artwork-tool-data")
            artworkTempData.mkdirs()
            for (seedFile in expectedSeedFiles) {
                bundledSeedDir.resolve(seedFile).copyTo(artworkTempData.resolve(seedFile))
            }
            val inspectRun = runProcess(
                executable = executableArtworkTool.absolutePath,
                args = listOf("inspect", "--data-directory", artworkTempData.absolutePath, "--json"),
                workingDir = scratchRoot,
            )
            check(inspectRun.exitCode == 0) {
                "Expected ship-artwork-tool inspect to exit 0, got ${inspectRun.exitCode}.\n" +
                        "stdout:\n${inspectRun.stdout}\nstderr:\n${inspectRun.stderr}"
            }
            val trimmedJson = inspectRun.stdout.trim()
            check(trimmedJson.startsWith("{") && trimmedJson.endsWith("}")
                    && trimmedJson.contains("\"operation\":\"inspect\"")
                    && trimmedJson.contains("\"status\":\"ok\"")
                    && trimmedJson.contains("\"exitCode\":0")
                    && trimmedJson.contains("\"v2\":{\"status\":\"absent\"")) {
                "Unexpected ship-artwork-tool inspect JSON output:\n${inspectRun.stdout}"
            }
            assertNoJavaFxOrJep472Warnings("ship-artwork-tool (inspect)", inspectRun)

            // 3. Parse STO-ASO.cfg and validate exact launcher contract
            val parsedCfg = parseJpackageCfg(mainCfg, appDir, binDir, rootDir)
            check(parsedCfg.mainClass == "com.kor.admiralty.ui.AdmiraltyConsole") {
                "Expected app.mainclass=com.kor.admiralty.ui.AdmiraltyConsole in $mainCfg, got ${parsedCfg.mainClass}."
            }
            check(parsedCfg.javaOptions.contains("--enable-native-access=javafx.graphics")) {
                "Missing --enable-native-access=javafx.graphics in $mainCfg: ${parsedCfg.javaOptions}"
            }
            val expectedVersionOpt = "-Djpackage.app-version=${expectedNumericVersion.get()}"
            check(parsedCfg.javaOptions.contains(expectedVersionOpt)) {
                "Missing $expectedVersionOpt in $mainCfg: ${parsedCfg.javaOptions}"
            }
            val bundledDataOption = parsedCfg.javaOptions.firstOrNull { it.startsWith("-Daso.bundled.data.dir=") }
            check(bundledDataOption != null) {
                "Missing -Daso.bundled.data.dir in $mainCfg: ${parsedCfg.javaOptions}"
            }
            val configuredBundledDir = File(bundledDataOption.substringAfter("=")).toPath().toRealPath()
            check(configuredBundledDir == bundledSeedDir.toPath().toRealPath()) {
                "Expected -Daso.bundled.data.dir to resolve to $bundledSeedDir but resolved to $configuredBundledDir."
            }
            val bundledIconsOption = parsedCfg.javaOptions.firstOrNull { it.startsWith("-Daso.bundled.icons.dir=") }
            check(bundledIconsOption != null) {
                "Missing -Daso.bundled.icons.dir in $mainCfg: ${parsedCfg.javaOptions}"
            }
            val configuredBundledIconsDir = File(bundledIconsOption.substringAfter("=")).toPath().toRealPath()
            check(configuredBundledIconsDir == bundledIconsDir.toPath().toRealPath()) {
                "Expected -Daso.bundled.icons.dir to resolve to $bundledIconsDir but resolved to $configuredBundledIconsDir."
            }
            val appRootOption = parsedCfg.javaOptions.firstOrNull { it.startsWith("-Daso.app.root=") }
            check(appRootOption != null) {
                "Missing -Daso.app.root in $mainCfg: ${parsedCfg.javaOptions}"
            }
            val configuredAppRoot = File(appRootOption.substringAfter("=")).toPath().toRealPath()
            check(configuredAppRoot == rootDir.toPath().toRealPath()) {
                "Expected -Daso.app.root to resolve to $rootDir but resolved to $configuredAppRoot."
            }
            check(parsedCfg.classpathEntries.isNotEmpty()) {
                "Parsed zero classpath entries from $mainCfg."
            }
            for (cpEntry in parsedCfg.classpathEntries) {
                check(cpEntry.exists()) { "Classpath entry from $mainCfg does not exist: $cpEntry" }
                check(!(cpEntry.name.startsWith("javafx-") && cpEntry.name.endsWith(".jar"))) {
                    "STO-ASO.cfg must not place OpenJFX JARs on classpath: $cpEntry"
                }
            }

            val parsedToolCfg = parseJpackageCfg(artworkToolCfg, appDir, binDir, rootDir)
            check(parsedToolCfg.mainClass == "com.kor.admiralty.ui.artwork.ShipArtworkTool") {
                "Expected ShipArtworkTool mainclass in $artworkToolCfg, got ${parsedToolCfg.mainClass}."
            }
            check(parsedToolCfg.javaOptions.contains("-Djava.awt.headless=true")) {
                "Expected -Djava.awt.headless=true in $artworkToolCfg: ${parsedToolCfg.javaOptions}"
            }
            if (os == OperatingSystemFamily.MACOS) {
                check(parsedToolCfg.javaOptions.contains("-Dapple.awt.UIElement=true")) {
                    "Expected -Dapple.awt.UIElement=true in $artworkToolCfg on macOS: ${parsedToolCfg.javaOptions}"
                }
            }

            // 4. Stage a temporary copy of the stripped bundled runtime + host JDK 25 bin/java stub so
            //    BuildArtifactBootstrapProbe executes directly on the bundled jlink image (lib/modules +
            //    bundled OpenJFX native libraries) without mutating the shipped app-image.
            copyDirectoryPreservingLinks(runtimeDir.toPath(), probeRuntimeDir.toPath())
            val probeRuntimeJava = probeRuntimeDir.resolve(runtimeJavaRelative)
            probeRuntimeJava.parentFile.mkdirs()
            Files.copy(
                hostJdkJavaLauncher.get().asFile.toPath(),
                probeRuntimeJava.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
            )
            probeRuntimeJava.setExecutable(true)

            val modulesRun = runProcess(
                executable = probeRuntimeJava.absolutePath,
                args = listOf("--list-modules"),
                workingDir = scratchRoot,
            )
            check(modulesRun.exitCode == 0) {
                "Bundled runtime --list-modules failed (${modulesRun.exitCode}):\n${modulesRun.stderr}"
            }
            val listedModules = modulesRun.stdout.lines()
                .map { it.trim().substringBefore('@') }
                .filter { it.isNotEmpty() }
                .toSet()
            val expectedModules = setOf(
                "java.base",
                "java.compiler",
                "java.datatransfer",
                "java.desktop",
                "java.logging",
                "java.net.http",
                "java.prefs",
                "java.xml",
                "javafx.base",
                "javafx.controls",
                "javafx.graphics",
                "jdk.crypto.ec",
            )
            check(listedModules == expectedModules) {
                "Bundled jlink runtime modules differ from expected closure.\n" +
                        "Expected: $expectedModules\nActual:   $listedModules"
            }

            // 5. Invoke bundled runtime java with exact .cfg flags, simulated -Djpackage.app-path,
            //    and isolated temp ASO_DATA_DIR running BuildArtifactBootstrapProbe
            val neutralWorkDir = scratchRoot.resolve("neutral-cwd")
            neutralWorkDir.mkdirs()
            val isolatedDataDir = scratchRoot.resolve("seeded-user-data")
            check(!isolatedDataDir.exists()) { "Isolated ASO_DATA_DIR must start absent to verify atomic seeding." }

            val probeClasspath = (testClassesDirs.files.toList() + parsedCfg.classpathEntries)
                .distinctBy { it.canonicalFile }
                .joinToString(File.pathSeparator) { it.absolutePath }

            val probeArgs = mutableListOf<String>()
            probeArgs.addAll(parsedCfg.javaOptions)
            probeArgs.add("-Djpackage.app-path=${mainLauncher.absolutePath}")
            probeArgs.add("-Djava.awt.headless=true")
            probeArgs.add("-Dglass.platform=headless")
            probeArgs.add("-Dprism.order=sw")
            probeArgs.add("-cp")
            probeArgs.add(probeClasspath)
            probeArgs.add("com.kor.admiralty.ui.BuildArtifactBootstrapProbe")
            probeArgs.add(appDir.absolutePath)
            probeArgs.add(isolatedDataDir.absolutePath)
            probeArgs.add(expectedVersion.get())
            probeArgs.add("--verify-local-icons")

            val probeRun = runProcess(
                executable = probeRuntimeJava.absolutePath,
                args = probeArgs,
                workingDir = neutralWorkDir,
                extraEnv = mapOf("ASO_DATA_DIR" to isolatedDataDir.absolutePath),
            )
            check(probeRun.exitCode == 0) {
                "Bundled runtime BuildArtifactBootstrapProbe failed with exit ${probeRun.exitCode}.\n" +
                        "stdout:\n${probeRun.stdout}\nstderr:\n${probeRun.stderr}"
            }
            assertNoJavaFxOrJep472Warnings("bundled runtime BuildArtifactBootstrapProbe", probeRun)

            // 6. Verify atomic $APPDIR/data seeding and .bundled-seed.md5 marker
            for (seedFile in expectedSeedFiles) {
                check(isolatedDataDir.resolve(seedFile).isFile) {
                    "Expected seeded GameData file $seedFile in $isolatedDataDir."
                }
            }
            val bundledSeedMarker = isolatedDataDir.resolve(".bundled-seed.md5")
            check(bundledSeedMarker.isFile) {
                "Expected .bundled-seed.md5 marker in $isolatedDataDir after atomic seeding."
            }
            check(bundledSeedMarker.readBytes().contentEquals(bundledSeedDir.resolve("hashes.md5").readBytes())) {
                ".bundled-seed.md5 must match bundled \$APPDIR/data/hashes.md5."
            }
            check(isolatedDataDir.resolve("admirals.xml").isFile) {
                "Expected AppSession to create admirals.xml in seeded $isolatedDataDir."
            }
            check(!isolatedDataDir.resolve("ship-artwork-v2.zip").exists()) {
                "Bundled \$APPDIR/icons must satisfy unbundled Ship Artwork locally without creating ship-artwork-v2.zip."
            }
        } finally {
            PackagingFs.deleteDirectoryForcefully(probeRuntimeDir)
            shortPathCopyRoot?.let { PackagingFs.deleteDirectoryForcefully(it) }
        }
    }

    private fun copyDirectoryPreservingLinks(source: Path, target: Path) {
        Files.walkFileTree(source, object : SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                Files.createDirectories(target.resolve(source.relativize(dir)))
                return FileVisitResult.CONTINUE
            }

            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                val destination = target.resolve(source.relativize(file))
                if (Files.isSymbolicLink(file)) {
                    Files.createSymbolicLink(destination, Files.readSymbolicLink(file))
                } else {
                    Files.copy(file, destination, StandardCopyOption.COPY_ATTRIBUTES, LinkOption.NOFOLLOW_LINKS)
                }
                return FileVisitResult.CONTINUE
            }
        })
    }

    private data class ProcessResult(val exitCode: Int, val stdout: String, val stderr: String)

    private fun runProcess(
        executable: String,
        args: List<String>,
        workingDir: File,
        extraEnv: Map<String, String> = emptyMap(),
    ): ProcessResult {
        val stdout = ByteArrayOutputStream()
        val stderr = ByteArrayOutputStream()
        val result = execOperations.exec {
            this.executable = executable
            this.args = args
            this.workingDir = workingDir
            if (extraEnv.isNotEmpty()) {
                environment(extraEnv)
            }
            standardOutput = stdout
            errorOutput = stderr
            isIgnoreExitValue = true
        }
        return ProcessResult(
            exitCode = result.exitValue,
            stdout = stdout.toString(StandardCharsets.UTF_8),
            stderr = stderr.toString(StandardCharsets.UTF_8),
        )
    }

    private fun assertNoJavaFxOrJep472Warnings(label: String, result: ProcessResult) {
        val combined = "${result.stdout}\n${result.stderr}"
        val forbiddenSnippets = listOf(
            "WARNING: A restricted method",
            "restricted method in java.lang.System",
            "Unsupported JavaFX configuration",
        )
        for (snippet in forbiddenSnippets) {
            check(!combined.contains(snippet)) {
                "Unexpected runtime warning ('$snippet') during $label:\nstdout:\n${result.stdout}\nstderr:\n${result.stderr}"
            }
        }
    }

    private data class ParsedCfg(
        val mainClass: String?,
        val classpathEntries: List<File>,
        val javaOptions: List<String>,
    )

    private fun parseJpackageCfg(cfgFile: File, appDir: File, binDir: File, rootDir: File): ParsedCfg {
        fun expand(raw: String): String = raw
            .replace("\$APPDIR", appDir.absolutePath)
            .replace("\$BINDIR", binDir.absolutePath)
            .replace("\$ROOTDIR", rootDir.absolutePath)

        var section = ""
        var mainClass: String? = null
        val classpath = LinkedHashSet<File>()
        val javaOptions = mutableListOf<String>()

        for (rawLine in cfgFile.readLines(StandardCharsets.UTF_8)) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith(";")) {
                continue
            }
            if (line.startsWith("[") && line.endsWith("]")) {
                section = line.substring(1, line.length - 1).trim()
                continue
            }
            val eq = line.indexOf('=')
            if (eq <= 0) continue
            val key = line.substring(0, eq).trim()
            val value = expand(line.substring(eq + 1).trim())
            when (section) {
                "Application" -> when (key) {
                    "app.mainclass" -> mainClass = value
                    "app.mainjar" -> {
                        val jarFile = File(value).let { if (it.isAbsolute) it else appDir.resolve(value) }
                        classpath.add(jarFile)
                    }
                    "app.classpath" -> {
                        val cpFile = File(value).let { if (it.isAbsolute) it else appDir.resolve(value) }
                        classpath.add(cpFile)
                    }
                }
                "JavaOptions" -> if (key == "java-options") {
                    javaOptions.add(value)
                }
            }
        }
        return ParsedCfg(mainClass, classpath.toList(), javaOptions)
    }

    private fun readWindowsPeSubsystem(exeFile: File): Int {
        val bytes = exeFile.readBytes()
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        check(bytes.size >= 0x40 && bytes[0] == 'M'.code.toByte() && bytes[1] == 'Z'.code.toByte()) {
            "Not a valid PE executable: $exeFile"
        }
        val peOffset = buf.getInt(0x3C)
        check(peOffset + 94 <= bytes.size
                && bytes[peOffset] == 'P'.code.toByte()
                && bytes[peOffset + 1] == 'E'.code.toByte()
                && bytes[peOffset + 2] == 0.toByte()
                && bytes[peOffset + 3] == 0.toByte()) {
            "Invalid PE signature in $exeFile"
        }
        // Optional header begins at peOffset + 24; Subsystem uint16 sits at offset 68 in both PE32 and PE32+.
        return buf.getShort(peOffset + 24 + 68).toInt() and 0xFFFF
    }
}

val generateVersionProperties = tasks.register<GenerateVersionPropertiesTask>("generateVersionProperties") {
    description = "Generates com/kor/admiralty/ui/resources/version.properties from gradle.properties."
    projectVersion = projectVersionString
    outputDir = layout.buildDirectory.dir("generated-resources/version")
}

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
            srcDir(generateVersionProperties)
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

    implementation("org.openjfx:javafx-controls:$openJfxVersion")
    implementation("io.github.mkpaz:atlantafx-base:3.0.0")
    implementation("io.github.mkpaz:atlantafx-decorations:3.0.0")
    implementation("org.commonmark:commonmark:0.33.0")
    implementation("jakarta.xml.bind:jakarta.xml.bind-api:4.0.6")
    runtimeOnly("org.glassfish.jaxb:jaxb-runtime:4.0.10")
    implementation("org.apache.commons:commons-csv:1.14.1")

    testImplementation("org.junit.jupiter:junit-jupiter:5.12.2")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.12.2")
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 25
}

tasks.jar {
    manifest {
        attributes[Attributes.Name.MAIN_CLASS.toString()] = "com.kor.admiralty.ui.AdmiraltyConsole"
        attributes[Attributes.Name.IMPLEMENTATION_VERSION.toString()] = projectVersionString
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
    inputs.file("gradle.properties")
        .withPropertyName("gradleProperties")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.files(fileTree("packaging/icons") { include("aso.*") })
        .withPropertyName("packagingIcons")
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

tasks.register<JavaExec>("captureUiVisualBaselines") {
    group = "verification"
    description = "Captures Light and Dark Variant A 1280x800 JavaFX visual baselines beneath build/ui-visual-baselines. Supports optional <outputDir> and --compare <baselineDir> via --args."
    dependsOn(tasks.testClasses)
    javaLauncher = javaToolchains.launcherFor {
        languageVersion = JavaLanguageVersion.of(25)
    }
    mainClass = "com.kor.admiralty.ui.UiVisualBaselines"
    classpath = testAppRuntimeClasspath
    jvmArgumentProviders.add(JavaFxModulePathArgumentProvider(testFxModules))
    systemProperty("java.awt.headless", "true")
    systemProperty("glass.platform", "headless")
    systemProperty("prism.order", "sw")
    workingDir = layout.projectDirectory.asFile
}

tasks.register<JavaExec>("nativeUiSmoke") {
    group = "verification"
    description = "Runs opt-in non-headless native OS Glass UI verification. Pass --args=\"--smoke\" or --args=\"--interactive\"."
    dependsOn(tasks.testClasses)
    javaLauncher = javaToolchains.launcherFor {
        languageVersion = JavaLanguageVersion.of(25)
    }
    mainClass = "com.kor.admiralty.ui.NativeUiSmoke"
    classpath = testAppRuntimeClasspath
    jvmArgumentProviders.add(JavaFxModulePathArgumentProvider(testFxModules))
    systemProperty("java.awt.headless", "false")
    workingDir = layout.projectDirectory.asFile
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

tasks.register<JavaExec>("run") {
    group = "application"
    description = "Runs the JavaFX AdmiraltyConsole desktop application."
    dependsOn(tasks.classes)
    javaLauncher = javaToolchains.launcherFor {
        languageVersion = JavaLanguageVersion.of(25)
    }
    mainClass = "com.kor.admiralty.ui.AdmiraltyConsole"
    classpath = files(sourceSets.main.get().output, mainAppRuntimeDependencies)
    jvmArgumentProviders.add(JavaFxModulePathArgumentProvider(mainFxModules))
    workingDir = layout.projectDirectory.asFile
}

val verifyAppJar = tasks.register("verifyAppJar") {
    group = "verification"
    description = "Verifies the Admiralty application JAR manifest, version resource, and non-shaded boundary."
    dependsOn(tasks.jar)

    val archiveFile = tasks.jar.flatMap { it.archiveFile }
    val intendedResources = fileTree("src/com") {
        exclude("**/*.java", "**/graphify-out/**")
    }
    val srcDirectory = layout.projectDirectory.dir("src").asFile
    val obsoleteSourceManifest = layout.projectDirectory.file("src/META-INF/MANIFEST.MF").asFile
    val expectedVersion = projectVersionString
    val versionResourceEntry = "com/kor/admiralty/ui/resources/version.properties"
    inputs.file(archiveFile)
    inputs.files(intendedResources)
    inputs.property("expectedVersion", expectedVersion)

    doLast {
        val expectedMainClass = "com.kor.admiralty.ui.AdmiraltyConsole"
        val expectedResources = intendedResources.files
            .map { it.relativeTo(srcDirectory).invariantSeparatorsPath }
            .toSet() + versionResourceEntry

        JarFile(archiveFile.get().asFile).use { archive ->
            val mainClass = archive.manifest.mainAttributes.getValue(Attributes.Name.MAIN_CLASS)
            check(mainClass == expectedMainClass) {
                "Expected Main-Class $expectedMainClass but found ${mainClass ?: "no value"}."
            }
            val implementationVersion =
                archive.manifest.mainAttributes.getValue(Attributes.Name.IMPLEMENTATION_VERSION)
            check(!implementationVersion.isNullOrBlank() && implementationVersion == expectedVersion) {
                "Expected Implementation-Version $expectedVersion but found ${implementationVersion ?: "no value"}."
            }

            val versionEntry = archive.getJarEntry(versionResourceEntry)
            check(versionEntry != null) {
                "The JAR is missing generated $versionResourceEntry."
            }
            val versionProps = Properties()
            archive.getInputStream(versionEntry).use { stream ->
                InputStreamReader(stream, StandardCharsets.UTF_8).use { reader ->
                    versionProps.load(reader)
                }
            }
            check(versionProps.getProperty("version") == expectedVersion) {
                "Expected $versionResourceEntry version=$expectedVersion but found ${versionProps.getProperty("version")}."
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
                "Packaged resources differ from src/com + version.properties: " +
                        "missing=${expectedResources - packagedResources}, " +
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
            check(entries.none {
                it.startsWith("javafx/") || it.startsWith("com/sun/javafx/") || it.contains("javafx-")
            }) {
                "The JAR contains shaded JavaFX content."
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
        explodedBootstrapDirectory.get().asFile.absolutePath,
        projectVersionString)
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
    args(installationDirectory.absolutePath, installationDirectory.absolutePath, projectVersionString)
}

tasks.check {
    dependsOn(verifyAppJar, verifyExplodedBootstrap, verifyPackagedBootstrap)
}

// -----------------------------------------------------------------------------
// Tier-2 Native Packaging: OpenJFX 27 JMODs, jlink, jpackage, Portable Archives
// -----------------------------------------------------------------------------

val gluonOpenJfxJmodsSpecs: Map<Pair<String, String>, OpenJfxJmodsSpec> = mapOf(
    (OperatingSystemFamily.WINDOWS to MachineArchitecture.X86_64) to OpenJfxJmodsSpec(
        archiveFileName = "openjfx-$openJfxVersion" + "_windows-x64_bin-jmods.zip",
        downloadUrl = "https://download2.gluonhq.com/openjfx/$openJfxVersion/openjfx-$openJfxVersion" +
                "_windows-x64_bin-jmods.zip",
        sha256 = "3778bc30311a535d879f50c02146a785563910b41e0025986eda903625052dcb",
    ),
    (OperatingSystemFamily.MACOS to MachineArchitecture.X86_64) to OpenJfxJmodsSpec(
        archiveFileName = "openjfx-$openJfxVersion" + "_osx-x64_bin-jmods.zip",
        downloadUrl = "https://download2.gluonhq.com/openjfx/$openJfxVersion/openjfx-$openJfxVersion" +
                "_osx-x64_bin-jmods.zip",
        sha256 = "bd4dc19c8acb4dad9636c312e9e426e4a0654a5f4147bdf76140b883d755689b",
    ),
    (OperatingSystemFamily.MACOS to MachineArchitecture.ARM64) to OpenJfxJmodsSpec(
        archiveFileName = "openjfx-$openJfxVersion" + "_osx-aarch64_bin-jmods.zip",
        downloadUrl = "https://download2.gluonhq.com/openjfx/$openJfxVersion/openjfx-$openJfxVersion" +
                "_osx-aarch64_bin-jmods.zip",
        sha256 = "a9bceb43a2b098435d996eee2b7e828d81d0e9e8bc183b7e8718ad100211d266",
    ),
    (OperatingSystemFamily.LINUX to MachineArchitecture.X86_64) to OpenJfxJmodsSpec(
        archiveFileName = "openjfx-$openJfxVersion" + "_linux-x64_bin-jmods.zip",
        downloadUrl = "https://download2.gluonhq.com/openjfx/$openJfxVersion/openjfx-$openJfxVersion" +
                "_linux-x64_bin-jmods.zip",
        sha256 = "1a20903dc231f98d01a29c6eafa2cf7cb98d3dca2dcd0603462ca89d9c631dcc",
    ),
    (OperatingSystemFamily.LINUX to MachineArchitecture.ARM64) to OpenJfxJmodsSpec(
        archiveFileName = "openjfx-$openJfxVersion" + "_linux-aarch64_bin-jmods.zip",
        downloadUrl = "https://download2.gluonhq.com/openjfx/$openJfxVersion/openjfx-$openJfxVersion" +
                "_linux-aarch64_bin-jmods.zip",
        sha256 = "544c62d2e56de8c16a38cf75ace5184cb59c741096160b25be9a269626497224",
    ),
)

val hostJmodsSpec: OpenJfxJmodsSpec? = gluonOpenJfxJmodsSpecs[hostOsFamily to hostArch]
val jfxJmodsOverridePath: String? = providers.gradleProperty("javafx.jmods.dir")
    .orElse(providers.environmentVariable("PATH_TO_FX_MODS"))
    .map { it.trim() }
    .filter { it.isNotEmpty() }
    .orNull

val jdk25InstallationDir = javaToolchains.launcherFor {
    languageVersion = JavaLanguageVersion.of(25)
}.map { it.metadata.installationPath }

fun hostBinaryName(baseName: String): String =
    if (hostOsFamily == OperatingSystemFamily.WINDOWS) "$baseName.exe" else baseName

val openJfxJmodsOutputDir = layout.buildDirectory.dir("openjfx-jmods")
val jpackageInputDir = layout.buildDirectory.dir("jpackage-input")
val customRuntimeDir = layout.buildDirectory.dir("jlink-runtime")
val jpackageAppImageDir = layout.buildDirectory.dir("app-image")
val shipArtworkToolLauncherPropertiesFile =
    layout.buildDirectory.file("jpackage-launchers/ship-artwork-tool.properties")
val openJfxJmodsCacheDir = gradle.gradleUserHomeDir.resolve("caches/sto-aso/openjfx-jmods")

val prepareOpenJfxJmods = tasks.register<PrepareOpenJfxJmodsTask>("prepareOpenJfxJmods") {
    group = "distribution"
    description = "Downloads and SHA-256-verifies host Gluon OpenJFX 27 JMODs unless an override directory is set."
    if (hostJmodsSpec != null) {
        downloadUrl = hostJmodsSpec.downloadUrl
        expectedSha256 = hostJmodsSpec.sha256
        archiveFileName = hostJmodsSpec.archiveFileName
    }
    cacheDirectory = openJfxJmodsCacheDir
    outputDir = openJfxJmodsOutputDir
    val hasOverride = jfxJmodsOverridePath != null
    onlyIf { !hasOverride }
}

val stageJpackageInput = tasks.register<Sync>("stageJpackageInput") {
    group = "distribution"
    description = "Stages application JAR, non-JavaFX runtime JARs, read-only seed GameData into \$APPDIR/data, and Ship icons into \$APPDIR/icons."
    dependsOn(tasks.jar)
    from(tasks.jar.flatMap { it.archiveFile })
    from(mainAppRuntimeDependencies)
    from("data") {
        include("*.csv", "hashes.md5")
        into("data")
    }
    from("icons") {
        include("*.png")
        into("icons")
    }
    into(jpackageInputDir)
}

val buildCustomRuntime = tasks.register<Exec>("buildCustomRuntime") {
    group = "distribution"
    description = "Links a minimal JDK 25 + OpenJFX 27 runtime image via jlink (JEP 493 compatible)."
    dependsOn(prepareOpenJfxJmods)

    val jlinkExecutable = jdk25InstallationDir.map {
        it.file("bin/${hostBinaryName("jlink")}").asFile.absolutePath
    }
    executable = jlinkExecutable.get()

    val effectiveJmodsDirPath: Provider<String> = if (jfxJmodsOverridePath != null) {
        providers.provider { File(jfxJmodsOverridePath).absolutePath }
    } else {
        prepareOpenJfxJmods.flatMap { task -> task.outputDir.map { it.asFile.absolutePath } }
    }
    val effectiveJmodsFiles: FileCollection = if (jfxJmodsOverridePath != null) {
        fileTree(File(jfxJmodsOverridePath)) { include("**/*.jmod") }
    } else {
        fileTree(prepareOpenJfxJmods.flatMap { it.outputDir }) { include("*.jmod") }
    }

    val runtimeOutProperty = objects.directoryProperty().convention(customRuntimeDir)
    argumentProviders.add(
        JlinkArgumentProvider(
            jfxJmodsFiles = effectiveJmodsFiles,
            jfxJmodsDirectoryPath = effectiveJmodsDirPath,
            jdkInstallationPath = jdk25InstallationDir.map { it.asFile.absolutePath },
            runtimeOutputDir = runtimeOutProperty,
        )
    )

    val outDirForClean = customRuntimeDir
    doFirst {
        // jlink refuses to run if the --output directory already exists.
        PackagingFs.deleteDirectoryForcefully(outDirForClean.get().asFile)
    }
    doLast {
        val runtimeRoot = outDirForClean.get().asFile
        val legalDir = runtimeRoot.resolve("legal")
        check(legalDir.isDirectory && !legalDir.list().isNullOrEmpty()) {
            "Custom jlink runtime must preserve legal/ notices: $legalDir"
        }
        val releaseText = runtimeRoot.resolve("release").readText(StandardCharsets.UTF_8)
        check(releaseText.contains("javafx.controls")) {
            "Custom jlink runtime is missing javafx.controls in release file."
        }
        for (forbidden in listOf("javafx.swing", "javafx.fxml", "javafx.web")) {
            check(!releaseText.contains(forbidden)) {
                "Custom jlink runtime must not include $forbidden."
            }
        }
    }
}

val generateShipArtworkToolLauncherProperties =
    tasks.register<GenerateShipArtworkToolLauncherPropertiesTask>("generateShipArtworkToolLauncherProperties") {
        description = "Generates host-specific jpackage --add-launcher properties for ship-artwork-tool."
        osFamily = hostOsFamily
        outputFile = shipArtworkToolLauncherPropertiesFile
    }

val hostIconFile = when (hostOsFamily) {
    OperatingSystemFamily.WINDOWS -> layout.projectDirectory.file("packaging/icons/aso.ico")
    OperatingSystemFamily.MACOS -> layout.projectDirectory.file("packaging/icons/aso.icns")
    else -> layout.projectDirectory.file("packaging/icons/aso.png")
}

val packageAppImage = tasks.register<Exec>("packageAppImage") {
    group = "distribution"
    description = "Packages the self-contained STO-ASO app-image with bundled ship-artwork-tool via jpackage."
    dependsOn(stageJpackageInput, buildCustomRuntime, generateShipArtworkToolLauncherProperties)

    val jpackageExecutable = jdk25InstallationDir.map {
        it.file("bin/${hostBinaryName("jpackage")}").asFile.absolutePath
    }
    executable = jpackageExecutable.get()

    val destDirProperty = objects.directoryProperty().convention(jpackageAppImageDir)
    val inputDirProperty = objects.directoryProperty().convention(jpackageInputDir)
    val runtimeDirProperty = objects.directoryProperty().convention(customRuntimeDir)
    val iconProperty = objects.fileProperty().convention(hostIconFile)
    val launcherPropsProperty = objects.fileProperty().convention(
        generateShipArtworkToolLauncherProperties.flatMap { it.outputFile }
    )
    val bundleNameProperty = objects.property(String::class.java).convention(appBundleName)
    val mainJarProperty = objects.property(String::class.java).convention(tasks.jar.flatMap { it.archiveFileName })
    val numericVersionProperty = objects.property(String::class.java).convention(numericAppVersionString)

    argumentProviders.add(
        JpackageAppImageArgumentProvider(
            inputDir = inputDirProperty,
            runtimeDir = runtimeDirProperty,
            iconFile = iconProperty,
            shipArtworkToolProperties = launcherPropsProperty,
            bundleName = bundleNameProperty,
            mainJarName = mainJarProperty,
            numericAppVersion = numericVersionProperty,
            destDir = destDirProperty,
        )
    )

    val outDirForClean = jpackageAppImageDir
    doFirst {
        val dir = outDirForClean.get().asFile
        PackagingFs.deleteDirectoryForcefully(dir)
        dir.mkdirs()
    }
}

val hostArchSlug = if (hostArch == MachineArchitecture.ARM64) "arm64" else "x64"
val distributionsDir = layout.buildDirectory.dir("distributions")

when (hostOsFamily) {
    OperatingSystemFamily.WINDOWS -> {
        tasks.register<Zip>("packagePortableArchive") {
            group = "distribution"
            description = "Packs the Windows STO-ASO app-image into a portable ZIP archive."
            dependsOn(packageAppImage)
            from(jpackageAppImageDir)
            destinationDirectory = distributionsDir
            archiveFileName = "$appBundleName-$projectVersionString-windows-$hostArchSlug.zip"
        }
    }
    OperatingSystemFamily.MACOS -> {
        tasks.register<Exec>("packagePortableArchive") {
            group = "distribution"
            description = "Packs the macOS STO-ASO.app bundle with ditto preserving symlinks and permissions."
            dependsOn(packageAppImage)
            val sourceApp = jpackageAppImageDir.map { it.dir("$appBundleName.app") }
            val archiveOut = distributionsDir.map {
                it.file("$appBundleName-$projectVersionString-macos-$hostArchSlug.zip")
            }
            inputs.dir(sourceApp)
            outputs.file(archiveOut)
            executable = "ditto"
            doFirst {
                val outFile = archiveOut.get().asFile
                outFile.parentFile.mkdirs()
                outFile.delete()
            }
            argumentProviders.add(CommandLineArgumentProvider {
                listOf(
                    "-c", "-k", "--keepParent",
                    sourceApp.get().asFile.absolutePath,
                    archiveOut.get().asFile.absolutePath,
                )
            })
        }
    }
    else -> {
        tasks.register<Exec>("packagePortableArchive") {
            group = "distribution"
            description = "Packs the Linux STO-ASO app-image into a tar.gz archive preserving POSIX permissions and symlinks."
            dependsOn(packageAppImage)
            val sourceParent = jpackageAppImageDir
            val archiveOut = distributionsDir.map {
                it.file("$appBundleName-$projectVersionString-linux-$hostArchSlug.tar.gz")
            }
            inputs.dir(sourceParent)
            outputs.file(archiveOut)
            executable = "tar"
            doFirst {
                val outFile = archiveOut.get().asFile
                outFile.parentFile.mkdirs()
                outFile.delete()
            }
            argumentProviders.add(CommandLineArgumentProvider {
                listOf(
                    "-czf", archiveOut.get().asFile.absolutePath,
                    "-C", sourceParent.get().asFile.absolutePath,
                    appBundleName,
                )
            })
        }
    }
}

tasks.register<VerifyAppImageTask>("verifyAppImage") {
    group = "verification"
    description = "Verifies bundled ship-artwork-tool, STO-ASO.cfg, \$APPDIR/data seeding, Strings.Version(), and Headless Glass."
    dependsOn(packageAppImage, tasks.testClasses)
    appImageDir = jpackageAppImageDir
    testClassesDirs.from(sourceSets.test.get().output)
    hostJdkJavaLauncher = jdk25InstallationDir.map { it.file("bin/${hostBinaryName("java")}") }
    osFamily = hostOsFamily
    bundleName = appBundleName
    expectedVersion = projectVersionString
    expectedNumericVersion = numericAppVersionString
    outputs.upToDateWhen { false }
}

tasks.wrapper {
    gradleVersion = "9.7.1"
    distributionType = Wrapper.DistributionType.BIN
    distributionSha256Sum = "acd53f1edaf02f1a8ff99879f8a34b302661a057d9b063ae9e35b552f804d20a"
}
