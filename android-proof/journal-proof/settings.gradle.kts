pluginManagement {
    repositories {
        maven { url = uri("https://dl.google.com/dl/android/maven2/") }
        maven { url = uri("https://repo.maven.apache.org/maven2/") }
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        // Byte-verified official Google Maven artifacts; provisioning is explicit and separate.
        exclusiveContent {
            forRepository {
                maven { url = uri("../../.local-deps/bundled-sqlite-diagnostic-2.7.1/repository") }
            }
            filter { includeGroup("androidx.sqlite"); includeGroup("androidx.annotation") }
        }
        maven { url = uri("https://dl.google.com/dl/android/maven2/") }
        maven { url = uri("https://repo.maven.apache.org/maven2/") }
    }
}
rootProject.name = "pat-journal-proof"
include(":environment-check")
