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
        maven("https://repo.opencollab.dev/maven-releases/")
        // OpenCollab publishes timestamped snapshots in Maven snapshot layout.
        // Do not filter this repository by the literal "-SNAPSHOT" suffix.
        maven("https://repo.opencollab.dev/maven-snapshots/")
    }
}
rootProject.name = "BedrockHost"
include(":app")
