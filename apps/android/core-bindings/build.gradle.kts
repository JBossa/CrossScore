import org.gradle.api.tasks.testing.Test

// Bindings de Kotlin del core en Rust (UniFFI).
// Compila core/ con cargo-ndk para las ABIs de Android y genera el código Kotlin a partir de la
// biblioteca recién construida, así bindings y biblioteca nunca se desfasan. Nada de esto se versiona.
plugins {
    alias(libs.plugins.androidLibrary)
    alias(libs.plugins.kotlinAndroid)
}

val coreDir: File = rootDir.resolve("../../core").canonicalFile
val rustJniLibsDir = layout.buildDirectory.dir("rustJniLibs")
val uniffiKotlinDir = layout.buildDirectory.dir("generated/uniffi")

android {
    namespace = "dev.logros.core.ffi"
    compileSdk = 36
    ndkVersion = "28.2.13676358"

    defaultConfig {
        minSdk = 29
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    sourceSets["main"].jniLibs.srcDir(rustJniLibsDir)
    sourceSets["main"].kotlin.srcDir(uniffiKotlinDir)
}

kotlin {
    jvmToolchain(21)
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

val buildRustAndroid by tasks.registering(Exec::class) {
    group = "rust"
    description = "Compila logros-ffi para arm64-v8a y x86_64 con cargo-ndk."
    workingDir = coreDir
    inputs.dir(coreDir.resolve("crates"))
    inputs.files(coreDir.resolve("Cargo.toml"), coreDir.resolve("Cargo.lock"))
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

val generateUniffiKotlin by tasks.registering(Exec::class) {
    group = "rust"
    description = "Genera los bindings de Kotlin desde la biblioteca de Android recién compilada."
    dependsOn(buildRustAndroid)
    workingDir = coreDir
    inputs.dir(rustJniLibsDir)
    inputs.file(coreDir.resolve("crates/ffi/uniffi.toml"))
    outputs.dir(uniffiKotlinDir)
    doFirst {
        requireTool("cargo", "--version")
        delete(uniffiKotlinDir)
    }
    commandLine(
        "cargo", "run", "-q", "-p", "uniffi-bindgen", "--",
        "generate", "--no-format",
        "--library", rustJniLibsDir.get().file("arm64-v8a/liblogros_ffi.so").asFile.absolutePath,
        "--language", "kotlin",
        "--out-dir", uniffiKotlinDir.get().asFile.absolutePath,
    )
}

val hostLibrary: File = coreDir.resolve("target/debug/${System.mapLibraryName("logros_ffi")}")

val buildRustHost by tasks.registering(Exec::class) {
    group = "rust"
    description = "Compila logros-ffi para el PC, para las pruebas en la JVM."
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

tasks.named("preBuild") { dependsOn(generateUniffiKotlin) }

tasks.withType<Test>().configureEach {
    // La biblioteca nativa es una entrada de las pruebas: si el core cambia (aunque su API no),
    // las pruebas se vuelven a ejecutar en lugar de quedar UP-TO-DATE o salir de la caché.
    inputs.files(buildRustHost)
        .withPropertyName("rustHostLibrary")
        .withPathSensitivity(PathSensitivity.NONE)
    systemProperty("jna.library.path", hostLibrary.parentFile.absolutePath)
}

dependencies {
    implementation("net.java.dev.jna:jna:${libs.versions.jna.get()}@aar")
    // El JAR trae el jnidispatch de Windows/Linux/macOS que necesitan las pruebas en la JVM del PC.
    testImplementation(libs.jna)
    testImplementation(libs.kotlin.test)
}
