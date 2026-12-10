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
        // Xposed API 只发布在这个仓库，不在 Maven Central
        maven("https://api.xposed.info/")
    }
}

rootProject.name = "HyperAutoTask"

include(":app")
