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
// Surface Kotlin compile errors as GitHub Actions annotations so a
// failed build shows the exact file/line in the run summary.
println("::add-matcher::.github/kotlin-matcher.json")
rootProject.name = "Clypzo"
include(":app", ":tv-app")
