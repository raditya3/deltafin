plugins { alias(libs.plugins.android.library) }

java { toolchain { languageVersion = Versions.JAVA } }

/** Only used by the unit tests of the other modules, never part of the app. */
android {
    namespace = "dev.jdtech.jellyfin.testing"
    compileSdk = Versions.COMPILE_SDK
    compileSdkMinor = Versions.COMPILE_SDK_MINOR
    buildToolsVersion = Versions.BUILD_TOOLS

    defaultConfig { minSdk = Versions.MIN_SDK }

    buildTypes { register("staging") { initWith(getByName("release")) } }
}

dependencies {
    api(projects.data)
    api(projects.settings)
    api(libs.androidx.paging)
    api(libs.androidx.room3.runtime)
    api(libs.androidx.test.core)
    api(libs.jellyfin.core)
    api(libs.junit)
    api(libs.kotlinx.coroutines.test)
    api(libs.kotlinx.serialization.json)
    api(libs.okhttp.mockwebserver)
    api(libs.robolectric)
    api(libs.slf4j.api)
}
