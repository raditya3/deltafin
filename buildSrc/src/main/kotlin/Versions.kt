import org.gradle.api.JavaVersion

object Versions {
    // Set by the release workflow, so that every release can update the one before it
    private val BUILD_NUMBER = System.getenv("BUILD_NUMBER")?.toInt()

    val APP_CODE = 33 + (BUILD_NUMBER ?: 0)
    val APP_NAME = "1.1.0" + (BUILD_NUMBER?.let { "-$it" } ?: "")

    const val COMPILE_SDK = 37
    const val TARGET_SDK = 36
    const val MIN_SDK = 28
    const val BUILD_TOOLS = "37.0.0"

    val JAVA = JavaVersion.VERSION_21
}