import org.gradle.jvm.toolchain.JavaLanguageVersion

object Versions {
    // Both are set by the release workflow, and have to be read every time, because Gradle keeps this
    // object for the next build. The code always grows, so that a release can update the one before.
    val APP_CODE
        get() = 35 + (System.getenv("BUILD_NUMBER")?.toInt() ?: 0)

    // See .github/next-version.sh. Only releases have a version
    val APP_NAME
        get() = System.getenv("VERSION_NAME") ?: "dev"

    const val COMPILE_SDK = 37
    const val COMPILE_SDK_MINOR = 1
    // Findroid uses 37. With that, some devices with Android 17 don't give the video decoder access
    // to the memory of the app (seen on the emulator), so that ExoPlayer can't play anything.
    const val TARGET_SDK = 36
    const val MIN_SDK = 29
    const val BUILD_TOOLS = "37.0.0"

    val JAVA = JavaLanguageVersion.of(25)
}