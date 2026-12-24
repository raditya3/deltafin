import org.gradle.jvm.toolchain.JavaLanguageVersion

object Versions {
    // Set by the release workflow, so that every release can update the one before it. Has to be read
    // every time, because Gradle keeps this object for the next build.
    private val BUILD_NUMBER
        get() = System.getenv("BUILD_NUMBER")?.toInt()

    val APP_CODE
        get() = 35 + (BUILD_NUMBER ?: 0)

    val APP_NAME
        get() = "1.2.1" + (BUILD_NUMBER?.let { "-$it" } ?: "")

    const val COMPILE_SDK = 37
    const val COMPILE_SDK_MINOR = 1
    // Findroid uses 37. With that, some devices with Android 17 don't give the video decoder access
    // to the memory of the app (seen on the emulator), so that ExoPlayer can't play anything.
    const val TARGET_SDK = 36
    const val MIN_SDK = 29
    const val BUILD_TOOLS = "37.0.0"

    val JAVA = JavaLanguageVersion.of(17)
}