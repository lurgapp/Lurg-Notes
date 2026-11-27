import org.gradle.api.initialization.resolve.RepositoriesMode

pluginManagement {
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
    }
}

rootProject.name = "LurgNotes"

// Lurg Notes is a two-app monorepo. :mobile and :wear are separate APKs with
// the same applicationId, pro.lurg.notes, and can share a release key. :shared
// holds code used by both apps (notes core on Wear and the updater).
include(":mobile", ":wear", ":shared")
