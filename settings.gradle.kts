rootProject.name = "reveal-kt"

rootDir.resolve("reveal-kt").listFiles()
    ?.filter { it.resolve("build.gradle.kts").isFile }
    ?.forEach { include(":reveal-kt:${it.name}") }

pluginManagement {
    repositories {
        mavenCentral()
        gradlePluginPortal()
        mavenLocal()
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
    }
}
