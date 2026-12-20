pluginManagement {
    buildscript {
        repositories {
            google()
            mavenCentral()
        }
        dependencies {
            // Kotlin 2.4.0 metadata (used by sfsymbols-android:1.1.1) requires R8 >= 9.1.29;
            // AGP 8.10.1 bundles R8 8.10.24 which floods D8 with 244 MB of Lv0 stack traces.
            classpath("com.android.tools:r8:9.1.57")
        }
    }
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // NewPipeExtractor is only published through JitPack.
        maven("https://jitpack.io")
    }
}
rootProject.name = "Yuno"
include(":app")
