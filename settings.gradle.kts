pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

plugins {
    // Downloads a JDK 21 automatically when the machine running Gradle only has a different Java version.
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

rootProject.name = "NineTwoFivePermissions"

include("api", "plugin")

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)
    repositories {
        mavenCentral()
        // Paper API (also hosts the Folia scheduler API that Paper implements natively).
        maven("https://repo.papermc.io/repository/maven-public/") { name = "papermc" }
        // PlaceholderAPI (soft dependency).
        maven("https://repo.extendedclip.com/releases/") { name = "extendedclip" }
    }
}
