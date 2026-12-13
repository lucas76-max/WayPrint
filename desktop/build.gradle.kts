import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("jvm") version "2.5.0"
    id("org.jetbrains.compose") version "1.13.0"
    id("org.jetbrains.kotlin.plugin.compose") version "2.5.0"
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.2")
    implementation("net.java.dev.jna:jna:5.15.0")
    implementation("org.apache.pdfbox:pdfbox:2.0.31")
}

compose.desktop {
    application {
        mainClass = "dev.wayprint.desktop.MainKt"

        nativeDistributions {
            targetFormats(TargetFormat.Deb)
            packageName = "wayprint"
            packageVersion = "1.1.0"
            description = "WayPrint client for WalkPrint thermal printers"
            vendor = "WayPrint"
        }
    }
}
