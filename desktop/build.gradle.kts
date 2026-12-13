import java.util.Properties
import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose")
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

// The offline city list for sunrise/sunset is shared with the phone app.
sourceSets.main {
    resources.srcDir("../app/src/main/assets")
}

dependencies {
    implementation(project(":shared"))
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.11.0")
    implementation("org.json:json:20261213")
    // Windows APIs for theatre mode: screen colours (GDI) and what the PC is playing (WASAPI).
    implementation("net.java.dev.jna:jna-platform:5.19.1")
}

compose.desktop {
    application {
        mainClass = "com.actuallysmarthome.desktop.MainKt"
        // Packaging needs a full JDK (jpackage); Android Studio's bundled one can't do it.
        // Set packagingJdk in local.properties (not shared), or the PACKAGING_JDK environment variable.
        val localProps = Properties().apply {
            rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
        }
        ((findProperty("packagingJdk") as String?) ?: localProps.getProperty("packagingJdk") ?: System.getenv("PACKAGING_JDK"))
            ?.let { javaHome = it }
        // Small heap and a simple collector: this is a remote control, not a workstation app.
        jvmArgs += listOf("-Xmx192m", "--enable-native-access=ALL-UNNAMED", "-XX:+UseSerialGC", "-XX:TieredStopAtLevel=1", "-Dsun.java2d.d3d=true")

        nativeDistributions {
            targetFormats(TargetFormat.Msi)
            packageName = "Actually Smart"
            packageVersion = "1.1.0"
            description = "Fast, local control for lights and TVs"
            vendor = "Actually Smart Home"
            modules("jdk.unsupported", "java.naming")
            windows {
                menuGroup = "Actually Smart"
                shortcut = true
                perUserInstall = true
                upgradeUuid = "6f3b2d5e-4a9c-4d5e-9b1a-2c7e8f0a1d34"
                iconFile.set(project.file("icon.ico"))
            }
        }
    }
}
