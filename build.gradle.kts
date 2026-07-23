import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("jvm") version "2.4.10"
    `java-library`
    `maven-publish`
}

group = "com.broxus"
version = "0.1.0-SNAPSHOT"

repositories {
    mavenCentral()
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
    withSourcesJar()
    withJavadocJar()
}

kotlin {
    jvmToolchain(21)
    compilerOptions {
        jvmTarget = JvmTarget.JVM_21
    }
}

dependencies {
    api(kotlin("stdlib"))
    implementation("com.fasterxml.jackson.core:jackson-databind:2.20.1")
    implementation("com.palantir.javapoet:javapoet:0.17.0")
    implementation("net.java.dev.jna:jna:5.19.1")

    testImplementation(kotlin("test"))
    testImplementation("org.junit.jupiter:junit-jupiter:6.0.3")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:6.0.3")
}

val nativeManifest = layout.projectDirectory.file("native/Cargo.toml")
val nativeDebugTarget = layout.projectDirectory.dir("native/target/debug")
val nativeReleaseTarget = layout.projectDirectory.dir("native/target/release")
val generatedBindings = layout.buildDirectory.dir("generated/sources/uniffi/kotlin")

val hostOs = when {
    System.getProperty("os.name").startsWith("Mac", ignoreCase = true) -> "macos"
    System.getProperty("os.name").startsWith("Linux", ignoreCase = true) -> "linux"
    System.getProperty("os.name").startsWith("Windows", ignoreCase = true) -> "windows"
    else -> error("Unsupported host OS: ${System.getProperty("os.name")}")
}
val hostArch = when (System.getProperty("os.arch")) {
    "aarch64", "arm64" -> "aarch64"
    "amd64", "x86_64" -> "x86_64"
    else -> error("Unsupported host architecture: ${System.getProperty("os.arch")}")
}
val nativeFileName = when (hostOs) {
    "macos" -> "libnekoton_kotlin_native.dylib"
    "linux" -> "libnekoton_kotlin_native.so"
    "windows" -> "nekoton_kotlin_native.dll"
    else -> error("Unsupported host OS: $hostOs")
}
val nativeLibrary = nativeDebugTarget.file(nativeFileName)
val nativeReleaseLibrary = nativeReleaseTarget.file(nativeFileName)
val nativeClassifier = "$hostOs-$hostArch"

val cargoBuild = tasks.register<Exec>("cargoBuild") {
    group = "build"
    description = "Builds the host Rust native library."
    inputs.files(fileTree("native/src") { include("**/*.rs") })
    inputs.files("native/Cargo.toml", "native/Cargo.lock")
    outputs.file(nativeLibrary)
    commandLine(
        "cargo",
        "build",
        "--manifest-path",
        nativeManifest.asFile.absolutePath,
        "--lib",
    )
}

val cargoBuildRelease = tasks.register<Exec>("cargoBuildRelease") {
    group = "build"
    description = "Builds the optimized host Rust native library."
    inputs.files(fileTree("native/src") { include("**/*.rs") })
    inputs.files("native/Cargo.toml", "native/Cargo.lock")
    outputs.file(nativeReleaseLibrary)
    commandLine(
        "cargo",
        "build",
        "--release",
        "--manifest-path",
        nativeManifest.asFile.absolutePath,
        "--lib",
    )
}

val cleanGeneratedUniFfiBindings = tasks.register<Delete>("cleanGeneratedUniFfiBindings") {
    delete(generatedBindings)
}

val generateUniFfiBindings = tasks.register<Exec>("generateUniFfiBindings") {
    group = "code generation"
    description = "Generates internal Kotlin bindings from the Rust cdylib."
    dependsOn(cargoBuild, cleanGeneratedUniFfiBindings)
    inputs.file(nativeLibrary)
    inputs.file("native/uniffi.toml")
    outputs.dir(generatedBindings)
    workingDir(layout.projectDirectory.dir("native"))
    commandLine(
        "cargo",
        "run",
        "--manifest-path",
        nativeManifest.asFile.absolutePath,
        "--bin",
        "uniffi-bindgen",
        "--",
        "generate",
        nativeLibrary.asFile.absolutePath,
        "--language",
        "kotlin",
        "--out-dir",
        generatedBindings.get().asFile.absolutePath,
    )
}

kotlin.sourceSets.named("main") {
    kotlin.srcDir(generatedBindings)
}

tasks.named("compileKotlin") {
    dependsOn(generateUniFfiBindings)
}

tasks.named("sourcesJar") {
    dependsOn(generateUniFfiBindings)
}

tasks.test {
    dependsOn(cargoBuild)
    useJUnitPlatform()
    systemProperty(
        "uniffi.component.nekoton_kotlin_native.libraryOverride",
        nativeLibrary.asFile.absolutePath,
    )
    testLogging {
        exceptionFormat = TestExceptionFormat.FULL
        events("failed", "skipped")
        showStandardStreams = true
    }
}

val nativeJar = tasks.register<Jar>("nativeJar") {
    group = "build"
    description = "Packages the host native library as a classifier JAR."
    dependsOn(cargoBuildRelease)
    archiveClassifier = "native-$nativeClassifier"
    from(nativeReleaseLibrary) {
        into("META-INF/native/$nativeClassifier")
    }
}

tasks.assemble {
    dependsOn(nativeJar)
}

publishing {
    publications {
        create<MavenPublication>("nekotonKotlin") {
            from(components["java"])
            artifact(nativeJar)
            pom {
                name = "nekoton-kotlin"
                description = "Java-compatible Kotlin bindings for Nekoton"
                url = "https://github.com/broxus/nekoton-kotlin"
                licenses {
                    license {
                        name = "Apache License 2.0"
                        url = "https://www.apache.org/licenses/LICENSE-2.0.txt"
                    }
                }
            }
        }
    }
}
