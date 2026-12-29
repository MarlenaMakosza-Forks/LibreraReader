// The desktop reader is a build of its own: building or running it never configures the Android
// app, and needs no Android SDK. It shares the app's plain-Java TriliumNext code and strings.
rootProject.name = "librera-desktop"

dependencyResolutionManagement {
    repositories {
        mavenCentral()
    }
    versionCatalogs {
        create("libs") {
            from(files("../gradle/libs.versions.toml"))
        }
    }
}
