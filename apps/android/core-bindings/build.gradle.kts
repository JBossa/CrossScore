import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileSystemOperations
import org.gradle.api.file.RelativePath
import javax.inject.Inject

// Módulo KMP del core en Rust (UniFFI) y el dominio de Kotlin.
// Compila core/ para el host (escritorio y generación de bindings) y con cargo-ndk para Android.
// Nada de lo generado se versiona.
plugins {
    id("logros.kmp.library")
}

val coreDir: File = rootDir.resolve("../../core").canonicalFile
val rustJniLibsDir = layout.buildDirectory.dir("rustJniLibs")
val uniffiKotlinDir = layout.buildDirectory.dir("generated/uniffi")
val rustHostResourcesDir = layout.buildDirectory.dir("rustHostResources")
val hostLibrary: File = coreDir.resolve("target/debug/${System.mapLibraryName("logros_ffi")}")

/** Devuelve el prefijo de recursos JNA del host actual; se calcula solo al ejecutar la copia de escritorio. */
fun jnaResourcePrefix(): String {
    val os = System.getProperty("os.name").lowercase()
    val arch = System.getProperty("os.arch").lowercase()
    return when {
        "win" in os && (arch == "amd64" || arch == "x86_64") -> "win32-x86-64"
        "linux" in os && (arch == "amd64" || arch == "x86_64") -> "linux-x86-64"
        "mac" in os && (arch == "aarch64" || arch == "arm64") -> "darwin-aarch64"
        "mac" in os && (arch == "amd64" || arch == "x86_64") -> "darwin-x86-64"
        else -> throw GradleException("Plataforma de escritorio no soportada para JNA: $os / $arch")
    }
}

/** Falla con un mensaje claro si falta una herramienta, en lugar del error genérico de Exec. */
fun requireTool(vararg command: String) {
    val ok = runCatching {
        ProcessBuilder(*command).redirectErrorStream(true).start().run {
            inputStream.readAllBytes()
            waitFor() == 0
        }
    }.getOrDefault(false)
    if (!ok) {
        throw GradleException(
            "No se encontró `${command.joinToString(" ")}`. Ejecuta scripts/setup-toolchain.sh",
        )
    }
}

val ndkDirectory = androidComponents.sdkComponents.ndkDirectory

val buildRustHost by tasks.registering(Exec::class) {
    group = "rust"
    description = "Compila logros-ffi para el PC (escritorio, pruebas y generación de bindings)."
    workingDir = coreDir
    inputs.dir(coreDir.resolve("crates"))
    inputs.files(
        coreDir.resolve("Cargo.toml"),
        coreDir.resolve("Cargo.lock"),
        coreDir.resolve("rust-toolchain.toml"),
    )
    outputs.file(hostLibrary)
    doFirst { requireTool("cargo", "--version") }
    commandLine("cargo", "build", "-p", "logros-ffi")
}

val generateUniffiKotlin by tasks.registering(Exec::class) {
    group = "rust"
    description = "Genera los bindings de Kotlin desde la biblioteca del PC recién compilada."
    dependsOn(buildRustHost)
    workingDir = coreDir
    inputs.file(hostLibrary)
    inputs.file(coreDir.resolve("crates/ffi/uniffi.toml"))
    outputs.dir(uniffiKotlinDir)
    doFirst {
        requireTool("cargo", "--version")
        delete(uniffiKotlinDir)
    }
    commandLine(
        "cargo", "run", "-q", "-p", "uniffi-bindgen", "--",
        "generate", "--no-format",
        "--library", hostLibrary.absolutePath,
        "--language", "kotlin",
        "--out-dir", uniffiKotlinDir.get().asFile.absolutePath,
    )
}

val buildRustAndroid by tasks.registering(Exec::class) {
    group = "rust"
    description = "Compila logros-ffi para arm64-v8a y x86_64 con cargo-ndk."
    workingDir = coreDir
    inputs.dir(coreDir.resolve("crates"))
    inputs.files(
        coreDir.resolve("Cargo.toml"),
        coreDir.resolve("Cargo.lock"),
        coreDir.resolve("rust-toolchain.toml"),
    )
    outputs.dir(rustJniLibsDir)
    doFirst {
        requireTool("cargo", "--version")
        requireTool("cargo", "ndk", "--version")
        environment("ANDROID_NDK_HOME", ndkDirectory.get().asFile.absolutePath)
    }
    commandLine(
        "cargo", "ndk", "-t", "arm64-v8a", "-t", "x86_64",
        "-o", rustJniLibsDir.get().asFile.absolutePath,
        "build", "-p", "logros-ffi", "--release",
    )
}

val syncRustHostResources by tasks.registering(Sync::class) {
    group = "rust"
    description = "Copia la biblioteca nativa del PC al prefijo de recursos JNA para escritorio."
    into(rustHostResourcesDir)
    from(buildRustHost) {
        eachFile {
            relativePath = RelativePath(true, jnaResourcePrefix(), name)
        }
    }
}

kotlin {
    sourceSets {
        commonMain {
            kotlin.srcDir(generateUniffiKotlin)
            dependencies {
                api(libs.kotlinx.coroutines.core)
                api(libs.kotlinx.datetime)
            }
        }
        androidMain.dependencies {
            implementation("net.java.dev.jna:jna:${libs.versions.jna.get()}@aar")
            implementation(libs.tink.android)
            implementation(libs.androidx.datastore.preferences)
        }
        val desktopMain by getting {
            resources.srcDir(syncRustHostResources)
            dependencies {
                implementation(libs.jna)
                implementation(libs.jna.platform)
                implementation(libs.kotlinx.serialization.json)
            }
        }
        val desktopTest by getting {
            dependencies {
                implementation(libs.kotlin.test)
                implementation(libs.kotlinx.coroutines.test)
            }
        }
    }
}

/**
 * Expone la salida compartida de `buildRustAndroid` a cada variante de AGP mediante
 * `variant.sources.jniLibs.addGeneratedSourceDirectory`, para que AGP gestione la dependencia de tarea
 * sin compilar Rust una vez por variante.
 */
abstract class StageRustJniLibsTask : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sourceDir: DirectoryProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @get:Inject
    abstract val fs: FileSystemOperations

    @TaskAction
    fun stage() {
        fs.sync {
            from(sourceDir)
            into(outputDir)
        }
    }
}

android {
    namespace = "dev.logros.core.ffi"
    ndkVersion = "28.2.13676358"
}

androidComponents.onVariants { variant ->
    val capName = variant.name.replaceFirstChar { it.uppercaseChar() }
    val stageTask = tasks.register<StageRustJniLibsTask>("stage${capName}RustJniLibs") {
        group = "rust"
        description = "Prepara las bibliotecas nativas de Rust para la variante ${variant.name}."
        sourceDir.set(buildRustAndroid.map { rustJniLibsDir.get() })
    }
    variant.sources.jniLibs?.addGeneratedSourceDirectory(
        stageTask,
        StageRustJniLibsTask::outputDir,
    )
}
