buildscript {
    repositories {
        google()
        maven { name = "MavenCentralGoogleMirror"; url = uri("https://maven-central.storage-download.googleapis.com/maven2/") }
        mavenCentral()
    }
    dependencies {
        classpath("com.android.tools.build:gradle:9.3.1")
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.2.10")
        // #1352 libs:ui-nav-bars (Configs ▸ General / ▸ About) is Compose: its compiler plugin, same Kotlin
        classpath("org.jetbrains.kotlin:compose-compiler-gradle-plugin:2.2.10")
    }
}

allprojects {
    repositories {
        google()
        maven { name = "MavenCentralGoogleMirror"; url = uri("https://maven-central.storage-download.googleapis.com/maven2/") }
        // #1682 P2b the owner side's libadb-android (com.github.MuntashirAkon) is on JitPack; only when the owner side is built.
        // #2050 ahead of mavenCentral(): behind it, every libadb lookup reached Maven Central first and a 429 there
        // ended the resolution before JitPack was asked (Ship Cloud-C3-WebServer 47426655094).
        if ((gradle as ExtensionAware).extensions.extraProperties.let { it.has("adbOwnerSide") && it.get("adbOwnerSide") == true }) {
            maven { url = uri("https://jitpack.io") }
        }
        mavenCentral()
    }
}

tasks.register("clean").configure {
    delete("build")
}
