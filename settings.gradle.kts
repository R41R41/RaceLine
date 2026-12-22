pluginManagement {
    repositories {
        mavenCentral()
        gradlePluginPortal()
        maven("https://maven.fabricmc.net/")
        maven("https://maven.kikugie.dev/releases") { name = "KikuGie Releases" }
    }
}

plugins {
    id("dev.kikugie.stonecutter") version "0.10.1"
    // Picks net.fabricmc.fabric-loom-remap (< 26) or net.fabricmc.fabric-loom (>= 26) per node.
    id("dev.kikugie.loom-back-compat") version "0.4.4"
}

stonecutter {
    create(rootProject) {
        versions("1.21.11", "26.4.1")
        vcsVersion = "26.4.1"
    }
}

rootProject.name = "RaceLine"
