// SPDX-License-Identifier: Apache-2.0 OR Unlicense

import com.android.build.api.dsl.KotlinMultiplatformAndroidLibraryTarget

buildscript {
    configurations.configureEach {
        resolutionStrategy.eachDependency {
            when ("${requested.group}:${requested.name}") {
                "org.bouncycastle:bcprov-jdk18on",
                "org.bouncycastle:bcpkix-jdk18on",
                "org.bouncycastle:bcutil-jdk18on",
                -> useVersion("1.85")
                "com.google.guava:guava" -> useVersion("33.7.2-jre")
                "org.bitbucket.b_c:jose4j" -> useVersion("0.9.6")
                "org.jdom:jdom2" -> useVersion("2.0.6.1")
                "org.apache.commons:commons-lang3" -> useVersion("3.18.0")
                "org.apache.httpcomponents:httpclient" -> useVersion("4.5.14")
            }
            if (requested.group == "org.bouncycastle" && requested.name.endsWith("-jdk18on")) {
                because("Remediate transitive AGP 9.5.3 buildscript CVEs (CVE-2026-8763, CVE-2026-12860, CVE-2026-13506, CVE-2026-5588)")
            }
        }
    }
}

plugins {
    kotlin("multiplatform") version "2.5.0"
    id("com.android.kotlin.multiplatform.library") version "9.5.3"
    `maven-publish`
}

group = "net.hordeslop"
version = providers.gradleProperty("version").getOrElse("0.1.0")

kotlin {
    jvmToolchain(21)

    jvm {
        testRuns["test"].executionTask.configure {
            useJUnitPlatform()
        }
    }

    wasmJs {
        nodejs()
    }
    linuxX64()
    macosArm64()
    iosArm64()
    iosSimulatorArm64()
    mingwX64()

    targets.withType(KotlinMultiplatformAndroidLibraryTarget::class.java).configureEach {
        namespace = "net.hordeslop.resamplers"
        minSdk = 24
        compileSdk {
            version = release(37) {
                minorApiLevel = 1
            }
        }
        withHostTest {}
    }

    sourceSets {
        commonMain.dependencies {
            // Zero runtime dependencies
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}

publishing {
    repositories {
        maven {
            name = "GitHubPackages"
            url = uri("https://maven.pkg.github.com/horndogcop/resamplers")
            credentials {
                username = (findProperty("gpr.user") as String?) ?: System.getenv("GITHUB_ACTOR")
                password = (findProperty("gpr.key") as String?) ?: System.getenv("GITHUB_TOKEN")
            }
        }
    }

    publications.withType<MavenPublication>().configureEach {
        pom {
            name.set("resamplers")
            description.set("Zero-dependency Kotlin Multiplatform 2D image resampling and pixel-art scaling library.")
            url.set("https://github.com/horndogcop/resamplers")
            licenses {
                license {
                    name.set("Apache License, Version 2.0")
                    url.set("https://www.apache.org/licenses/LICENSE-2.0.txt")
                }
                license {
                    name.set("The Unlicense")
                    url.set("https://unlicense.org/")
                }
            }
            scm {
                url.set("https://github.com/horndogcop/resamplers")
                connection.set("scm:git:git://github.com/horndogcop/resamplers.git")
                developerConnection.set("scm:git:ssh://github.com/horndogcop/resamplers.git")
            }
        }
    }
}

tasks.register("checkLicenseHeaders") {
    group = "verification"
    description = "Verifies SPDX dual-license headers across Kotlin and Gradle files."
    val projectDirPath = layout.projectDirectory.asFile
    doLast {
        val expectedHeader = "SPDX-License-Identifier: Apache-2.0 OR Unlicense"
        val extensions = setOf("kt", "kts")
        val excludedDirs = setOf(".git", ".gradle", "build", ".github")
        val violations = projectDirPath.walkTopDown()
            .onEnter { dir -> dir.name !in excludedDirs }
            .filter { file -> file.isFile && file.extension in extensions }
            .filter { file ->
                val head = file.useLines { lines -> lines.take(5).joinToString("\n") }
                !head.contains(expectedHeader)
            }
            .map { file -> file.relativeTo(projectDirPath).path }
            .sorted()
            .toList()
        if (violations.isNotEmpty()) {
            throw GradleException(
                "Missing '$expectedHeader' header in:\n" + violations.joinToString("\n") { "  - $it" },
            )
        }
    }
}
