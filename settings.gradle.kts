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
rootProject.name = "ActuallySmartHome"
include(":shared") // lights, TVs, schedules, theatre maths: used by both apps
include(":app") // Android phone app
include(":desktop") // Windows PC app
