# PAT Android build environment smoke test

This isolated build verifies Android build tooling only. It contains a trivial
fictional marker compiled to DEX, no launcher/UI, no PAT sources, no persistence,
no requested permissions, and `allowBackup=false`. The APK is a debug build, not
a production application. No device or emulator was launched or contacted.

## Pinned environment

| Component | Version |
| --- | --- |
| Gradle / Wrapper | 9.9.1 |
| Android Gradle Plugin | 9.1.1 |
| Built-in Kotlin compiler and standard library | 2.2.10 |
| Installed JetBrains JDK | 25.0.4+-16339643-b508.27 |
| Compile/target SDK | 37 (installed Android 17/API 37.0, platform revision 2) |
| SDK Build Tools | 36.0.0 |
| Java/Kotlin bytecode target | 17 |
| Smoke module minimum SDK | 26; not an asserted PAT device-support policy |

The desktop Kotlin 2.4.0 build and protected sources remain unchanged. This smoke
test does not establish that PAT sources or JDBC are Android-compatible.

## Reproduce using provisioned artifacts

Run from the PAT repository root in PowerShell. These environment assignments
apply only to the current process and its children, not machine settings.

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
$env:GRADLE_USER_HOME = Join-Path (Get-Location) '.local-deps\android-build\gradle-user-home'
$env:TEMP = Join-Path (Get-Location) '.local-deps\android-build\temp'
$env:TMP = $env:TEMP
$env:ANDROID_USER_HOME = Join-Path (Get-Location) '.local-deps\android-build\android-user-home'
.\android-proof\gradlew.bat -p android-proof --no-daemon --offline --dependency-verification strict --rerun-tasks :environment-check:assembleDebug
```

The ignored `local.properties` points to the installed SDK. On another machine,
explicitly provision the same SDK/JDK and approved dependencies first. The Wrapper
distribution URL is pinned with a SHA-256 checksum; an empty Wrapper cache requires
approved provisioning even if Gradle's build arguments include `--offline`.
On this machine the previously verified ZIP seeded the Wrapper cache to avoid
another distribution download. Existing caches are not part of source control.

Repositories are restricted to Google Maven and Maven Central. No plugin portal,
JitPack, build scan or remote build cache is configured. SDK/toolchain automatic
downloads are disabled. A single-use local Gradle daemon still runs with
`--no-daemon`; the sandbox initially blocked its local connection. The authorized
build outside the sandbox succeeded without firewall changes.

## Integrity evidence

Before executing downloaded Gradle, its ZIP matched the official SHA-256. All
extracted distribution files were subsequently compared with that verified ZIP.
The generated Wrapper JAR matched its official SHA-256 before Wrapper execution.

| Artifact | Official SHA-256 |
| --- | --- |
| gradle-9.9.1-bin.zip | d8a18a7a841dd5df825d35a685fad6f2d7f12ac0c280e57b67c27b4a520ba228 |
| gradle-wrapper.jar | 621008afc4f5d59357fcf06ffa644dd5aade5e091bdc363742710445f73cdaf8 |

Cached primary JARs also matched these repository-published SHA-1 sidecars over
HTTPS (SHA-1 comparison is not signature authentication):

| Artifact | Published SHA-1 |
| --- | --- |
| gradle-9.1.1.jar | 62a383bdbf49b6fb5d4c63b0b2caf8798fd74328 |
| kotlin-compiler-embeddable-2.2.10.jar | 6882d39ef03b18879c1a5d2a83c2212361bed5fe |
| kotlin-stdlib-2.2.10.jar | 30de6faa127a4a012db8e71bf1b9c0a99b1402b2 |

Sources: `https://services.gradle.org/distributions/gradle-9.9.1-bin.zip`,
`https://gradle.org/release-checksums/`, Google Maven
`https://dl.google.com/dl/android/maven2/`, and Maven Central
`https://repo.maven.apache.org/maven2/`.

`gradle/verification-metadata.xml` records SHA-256 values for resolved dependency
artifacts/metadata; these were generated during initial trusted-source resolution,
not independently authenticated publisher signatures. Signature verification is
not claimed. Strict verification passed on the offline rebuild.
`environment-check/gradle.lockfile` records resolved module configurations, including
AGP's internal tooling configurations. Tooling dependencies do not imply PAT AI,
telemetry, emulator or device features were implemented or invoked.

## Executed results (2026-11-19)

| Check | Result |
| --- | --- |
| Existing Gradle ZIP and extracted files | PASS |
| Wrapper generation and official checksum | PASS |
| First build, installed JDK 25, dependency metadata/locks generated | PASS; 34 tasks executed |
| Wrapper offline rebuild with strict verification and rerun-tasks | PASS; 34 tasks executed |
| APK badging/permissions and merged manifest inspection | PASS; API 37, min 26, debug build, no permissions, backup disabled |
| Android runtime/persistence tests | NOT EXECUTED |
| Existing 109 JVM regressions during this provisioning assignment | NOT EXECUTED; previous passing results are historical |

Output: `environment-check/build/outputs/apk/debug/environment-check-debug.apk`.
Inspected output size: 843,238 bytes. SHA-256:
`44af9baf099dd299711ebce5160131957c279469ca5ab72a3369a6193fee4c2a`.
This is an artifact fingerprint, not a promise of byte-identical signed APKs on
another machine. The locally generated debug signing key remains ignored under
the dedicated Android user home.

Provisioned distribution/caches/temp/debug-key tree measured about 1.013 GB
(1,012,864,485 bytes) after the offline build; generated APK/build output is extra.
Caches may grow on subsequent tasks.

## Remaining limitations

- AGP emitted a warning about SDK XML version 4 versus parser support through 3.
  Compilation and packaging succeeded; other SDK operations are not validated.
- Gradle reported deprecated features incompatible with Gradle 10. No version
  upgrade or warning suppression was performed.
- Build success and offline dependency resolution do not prove Android execution,
  SQLite behavior, full network isolation, OS backup behavior or PAT persistence.
- Next work requires separate review: resume the bounded Android persistence
  proof, preserving all approved journal/codec/policy contracts. Emulator/device
  execution requires explicit authorization. No production UI belongs in this build.
