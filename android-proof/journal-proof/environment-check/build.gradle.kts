import java.security.MessageDigest

plugins { id("com.android.application") }

val portableSources = tasks.register<Sync>("portableSources") {
    from("../../../src/main/kotlin")
    from("../../../storage-contract/src/main/kotlin")
    from("../../../sqlite-journal/src/main/kotlin") { exclude("**/SQLiteJournal.kt") }
    into(layout.buildDirectory.dir("portable-sources"))
}
val verifyLocalSerialization = tasks.register("verifyLocalSerialization") {
    doLast {
        val pins = mapOf(
            "kotlinx-serialization-json-jvm-1.9.0.jar" to "d94cc34cae39246a1af74fda63f9c4812ce12216ef641d5fa3bbbb539a6922d8",
            "kotlinx-serialization-core-jvm-1.9.0.jar" to "1f0afa172110e45a7231ef1b44ae8fd84c1ebaff96f3fc3ad68ef8c48120b59c"
        )
        pins.forEach { (name, expected) ->
            val actual = MessageDigest.getInstance("SHA-256")
                .digest(file("../../../.local-deps/$name").readBytes()).joinToString("") { "%02x".format(it) }
            check(actual == expected) { "Local serialization checksum mismatch: $name" }
        }
    }
}
tasks.named("preBuild") { dependsOn(portableSources, verifyLocalSerialization) }
android {
    namespace = "pat.journalproof"
    compileSdk = 37
    buildToolsVersion = "36.0.0"
    defaultConfig {
        applicationId = "pat.journalproof"
        minSdk = 35 // Proof runs on API 37 only; not a supported-device policy.
        targetSdk = 37
        versionCode = 1
        versionName = "0.0.1"
        ndk { abiFilters += "x86_64" } // Authorized emulator only; no NDK build/download.
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    packaging { jniLibs.keepDebugSymbols += "**/*.so" }
    sourceSets.getByName("main") {
        kotlin.srcDir(layout.buildDirectory.dir("portable-sources").get().asFile)
        assets.srcDir("../../../storage-contract/golden")
    }
}
kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}
dependencies {
    implementation(files("../../../.local-deps/kotlinx-serialization-json-jvm-1.9.0.jar",
        "../../../.local-deps/kotlinx-serialization-core-jvm-1.9.0.jar"))
    implementation("org.jetbrains.kotlin:kotlin-stdlib:2.2.10") { version { strictly("2.2.10") } }
    implementation("androidx.sqlite:sqlite-bundled:2.7.1") { version { strictly("2.7.1") } }
    constraints {
        implementation("androidx.sqlite:sqlite:2.7.1") { version { strictly("2.7.1") } }
        implementation("androidx.annotation:annotation:1.9.1") { version { strictly("1.9.1") } }
    }
}
dependencyLocking { lockAllConfigurations() }
