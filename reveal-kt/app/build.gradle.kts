import com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar
import org.gradle.kotlin.dsl.register
import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi
import org.gradle.jvm.tasks.Jar

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.dokka)
    alias(libs.plugins.build.config)
    alias(libs.plugins.shadow)
    alias(libs.plugins.publish)
}

val revealKtVersion = providers.gradleProperty("revealKtVersion").get()
group = "dev.limebeck"
version = revealKtVersion

buildTimeConfig {
    config {
        destination.set(project.layout.buildDirectory.get().asFile)
        objectName.set("RevealkConfig")
        packageName.set("dev.limebeck.revealkt")
        configProperties {
            val version by string(revealKtVersion)
            val kotlinVersion by string(libs.versions.kotlin.get())
        }
    }
}

kotlin {
    jvm {
        testRuns["test"].executionTask.configure {
            useJUnitPlatform()
        }
        java {
            withSourcesJar()
        }
        @OptIn(ExperimentalKotlinGradlePluginApi::class)
        binaries {
            // Configures a JavaExec task named "runJvm" and a Gradle distribution for the "main" compilation in this target
            executable {
                mainClass.set("dev.limebeck.application.ApplicationKt")
            }
        }
    }
    js {
        binaries.executable()
        useCommonJs()
        browser {
            commonWebpackConfig {
                outputFileName = "revealkt.js"
                cssSupport {
                    enabled.set(true)
                }
            }
        }
    }
    sourceSets {
        named("commonMain") {
            dependencies {
                implementation(project(":reveal-kt:lib-dsl"))
                implementation(libs.kotlin.serialization)
            }
        }

        named("commonTest") {
            dependencies {
                implementation(kotlin("test"))
            }
        }

        named("jvmMain") {
            dependencies {
                implementation(libs.jsoup)
                implementation(kotlin("stdlib"))
                implementation(project(":reveal-kt:script-definition"))
                implementation(project(":reveal-kt:script-loader"))
//                implementation(libs.kotlin.serialization)
                implementation(libs.ktor.server.cio)
                implementation(libs.ktor.server.status.pages)
                implementation(libs.ktor.server.html.builder.jvm)
                implementation(libs.kxhtml.jvm)
                implementation(libs.logback)
                implementation(libs.slf4j)
                implementation(libs.clikt)
                implementation(libs.playwright)
            }
        }

        named("jvmTest") {
            dependencies {
                implementation(libs.pdfbox)
                implementation(libs.ktor.server.test.host)
            }
        }

        named("jsMain") {
            dependencies {
                implementation(kotlin("stdlib-js"))
//                implementation(libs.kotlin.serialization)

                implementation(libs.kotlin.extensions)
                npm("reveal.js", libs.versions.revealjs.get())
            }
        }

    }
}

val jvmProcessResources = tasks.named<Copy>("jvmProcessResources")

val jsCopyTask = tasks.register<Copy>("jsCopyTask") {
    val jsBrowserDistribution = tasks.named("jsBrowserDistribution")
    from(jsBrowserDistribution)
    into(jvmProcessResources.get().destinationDir.resolve("static"))
    excludes.add("*.zip")
    excludes.add("*.tar")
}

tasks.named<Jar>("jvmJar") {
    dependsOn(jsCopyTask)
    manifest.attributes["Main-Class"] = "dev.limebeck.application.ApplicationKt"
}

tasks.named("jvmTest") {
    dependsOn(jsCopyTask)
}

val shadow = tasks.getByName<ShadowJar>("shadowJar") {
    dependsOn(jsCopyTask) // make sure JS gets compiled first
    archiveClassifier.set("all")
    archiveFileName.set("revealkt.jar")
    filesMatching(listOf("META-INF/services/**", "META-INF/*.kotlin_module")) {
        duplicatesStrategy = DuplicatesStrategy.INCLUDE
    }
    mergeServiceFiles()
    mainClass = "dev.limebeck.application.ApplicationKt"
}

// Publish the JVM component so Maven/JBang can resolve its runtime dependencies.
publishing {
    publications.withType<MavenPublication>().configureEach {
        if (name == "jvm") {
            artifactId = "revealkt-cli"
            pom {
                name.set("RevealKt kotlin-wrapper CLI for Reveal JS library")
                description.set("Kotlin cli module for RevealKt kotlin-wrapper for Reveal JS library")
            }
        }
    }
}

// The browser bundle is embedded in the JVM resources, not published separately.
// Gradle can configure aggregate publish tasks before it assigns their publications.
tasks.withType<PublishToMavenRepository>().configureEach {
    onlyIf { publication.name == "jvm" }
}

tasks.withType<PublishToMavenLocal>().configureEach {
    onlyIf { publication.name == "jvm" }
}

tasks.withType<Sign>().configureEach {
    onlyIf { name == "signJvmPublication" }
}

// Integration tests exercise the same self-contained archive shipped to users.
tasks.named<Test>("jvmTest") {
    dependsOn(shadow)
    systemProperty("revealkt.cli.jar", shadow.archiveFile.get().asFile.absolutePath)
    maxHeapSize = "1g"
}

// The CLI supports the Java versions checked by `doctor` and CI; libraries keep the Java 11 target.
tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile>().configureEach {
    compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
}
tasks.withType<JavaCompile>().configureEach {
    options.release.set(21)
}
