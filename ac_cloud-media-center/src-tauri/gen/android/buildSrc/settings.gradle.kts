// #2050 buildSrc resolves its own plugins (kotlin-dsl) and their classpath. With no settings file Gradle asks only
// the Plugin Portal, which redirects every Central-hosted artifact to repo.maven.apache.org: a Maven Central 429
// failed Ship cloud-media-center 47441379502 there. Same order as the fleet (cloud-android-maven-mirror-guard.py).
pluginManagement {
    repositories {
        google()
        maven { name = "MavenCentralGoogleMirror"; url = uri("https://maven-central.storage-download.googleapis.com/maven2/") }
        gradlePluginPortal()
        mavenCentral()
    }
}
