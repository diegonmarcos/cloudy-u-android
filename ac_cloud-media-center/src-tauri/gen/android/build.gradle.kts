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
        mavenCentral()
    }
}

tasks.register("clean").configure {
    delete("build")
}
