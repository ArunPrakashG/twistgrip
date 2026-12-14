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
rootProject.name = "pitwall"
include(":app")
include(":core:protocol")
include(":core:designsystem")
include(":core:data")
include(":benchmark")
include(":wear")
include(":watchface")
