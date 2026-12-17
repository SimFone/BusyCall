// BusyCall's own additions to the app build, applied from app/build.gradle.kts with one line
// (UPSTREAM.md), so upstream's build file stays almost untouched.

dependencies {
    // QR setup codes (PLAN.md §5.1): ZXing's core decoder. Apache-2.0, pure Java, no transitive
    // dependencies, works offline, no Google services (guide §5). Only QRCodeReader is used.
    "implementation"("com.google.zxing:core:3.5.3")

    // java.time on Android 7–7.1 (minSdk 24, gradle/busycall-android.gradle). Google's backport,
    // compiled into the APK at build time; no runtime service.
    "coreLibraryDesugaring"("com.android.tools:desugar_jdk_libs:2.1.5")

    // JVM unit tests for BusyCall code (app/src/test/kotlin). They never touch Android or baresip.
    "testImplementation"("junit:junit:4.13.2")
    // Screenshots of the real screens at 240×320 from FakeBridge data (AGENTS.md §11), on the JVM:
    // no emulator needed. Test-only, never in the APK.
    "testImplementation"("org.robolectric:robolectric:4.18.1")
}

// The offline setup page ships in assets/, copied from tools/setup-code/ on every build
// (AGENTS.md §6a: never hand-edit the asset copy). app/src/main/assets/.gitignore keeps the
// copy out of git.
val copySetupPage by tasks.registering(Copy::class) {
    from(rootProject.file("tools/setup-code/busycall-setup.html"))
    into(project.file("src/main/assets"))
}

// preBuild comes before every variant task; lint reads src/main/assets without depending on it.
tasks.matching { it.name == "preBuild" || it.name.startsWith("lint") }.configureEach {
    if (name != copySetupPage.name) dependsOn(copySetupPage)
}

// Version, release signing and test options: the android {} block (gradle/busycall-android.gradle).
apply(from = rootProject.file("gradle/busycall-android.gradle"))
