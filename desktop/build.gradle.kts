plugins {
    java
    application
}

version = "0.1.0-dev"

// Shared with the Android app as they are: the ETAPI client, the queue, the sync with its
// derived IDs (the de-duplication), the book key and the TLS trust; and the WebDAV sync of the
// Librera folder with its client. Taken file by file: the desktop has its own small classes of
// the same names where the app's need Android (WebDavLog, WebDavAccount, NextcloudLogin).
val shared = listOf(
    "trilium/TriliumBookId", "trilium/TriliumClient", "trilium/TriliumNotes", "trilium/TriliumRunner",
    "trilium/TriliumStore", "trilium/TriliumSync", "trilium/TriliumTls",
    "drive/webdav/WebDavSync", "drive/webdav/WebDavClient",
).map { "com/foobnix/$it.java" }

val sharedSrc by tasks.registering(Sync::class) {
    from("../app/src/main/java") { include(shared) }
    into(layout.buildDirectory.dir("shared-src"))
}
val sharedTests by tasks.registering(Sync::class) {
    from("../app/src/test/java") { include("com/foobnix/trilium/Trilium*Test.java") }
    into(layout.buildDirectory.dir("shared-test-src"))
}

sourceSets {
    main { java { srcDir(sharedSrc) } }
    test { java { srcDir(sharedTests) } }
}

val mupdf = layout.buildDirectory.dir("mupdf")

dependencies {
    implementation(files(mupdf.map { it.file("libmupdf.jar") }))
    implementation(libs.okhttp3)
    implementation(libs.jsoup)
    implementation(libs.orgjson)
    // the XmlPullParser WebDavClient reads PROPFIND answers with, which Android has built in
    implementation(libs.kxml2)
    implementation("com.formdev:flatlaf:3.6")
    testImplementation(libs.junit)
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 21
    options.encoding = "UTF-8"
}

// The app's own TriliumNext strings, English and Polish, read as they are
tasks.processResources {
    from("../app/src/main/res/values/trilium_strings.xml") { into("trilium"); rename { "strings.xml" } }
    from("../app/src/main/res/values-pl/trilium_strings.xml") { into("trilium"); rename { "strings-pl.xml" } }
    from("../librera-round-128.png") { into("desktop"); rename { "icon.png" } }
    // Librera's base stylesheet: Librera's MuPDF has no default one of its own (html-parse.c)
    from("../app/src/main/assets/app-Librera-Tables.css") { into("desktop") }
}

val buildMupdf by tasks.registering(Exec::class) {
    description = "MuPDF's Java bindings for this machine, from the tree the Android build uses"
    commandLine("bash", "scripts/build-mupdf.sh")
    outputs.files(mupdf.map { it.file("libmupdf.jar") }, mupdf.map { it.file("libmupdf_java64.so") })
}
tasks.compileJava { dependsOn(buildMupdf) }

application {
    mainClass = "com.foobnix.desktop.Main"
    applicationName = "librera-desktop-dev"
}

tasks.named<JavaExec>("run") {
    jvmArgs("-Djava.library.path=${mupdf.get().asFile}", "--enable-native-access=ALL-UNNAMED")
}

val fixturesDir = layout.buildDirectory.dir("fixtures")
val fixtures by tasks.registering(Exec::class) {
    description = "Test books: Polish text, chapters, a repeated sentence (needs python-reportlab)"
    commandLine("python3", "scripts/make_fixtures.py", fixturesDir.get().asFile.absolutePath)
    inputs.files("scripts/make_fixtures.py", "../Builder/TestBook/trilium/make_fixtures.py")
    outputs.dir(fixturesDir)
}

tasks.test {
    jvmArgs("-Djava.library.path=${mupdf.get().asFile}", "--enable-native-access=ALL-UNNAMED")
    dependsOn(fixtures)
    systemProperty("librera.desktop.fixtures", fixturesDir.get().asFile.absolutePath)
    systemProperty("java.awt.headless", "true")
    environment("LIBRERA_DESKTOP_HOME", layout.buildDirectory.dir("test-home").get().asFile.absolutePath)
}

// src/dist/bin has the launcher: the native library's path and KDE's scale, which Gradle's own script lacks
tasks.startScripts { enabled = false }

tasks.installDist {
    from(mupdf.map { it.file("libmupdf_java64.so") }) { into("lib") }
    from(mupdf.map { it.file("MUPDF-COPYING") }) { into("licenses") }
    from("../LICENSE.txt") { into("licenses"); rename { "LIBRERA-LICENSE.txt" } }
}
