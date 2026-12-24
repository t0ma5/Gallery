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
        // Only for the text recognition, which is nowhere else
        maven("https://jitpack.io") {
            content { includeGroup("com.github.equationl.paddleocr4android") }
        }
    }
}
rootProject.name = "Gallery"
include(":app")
