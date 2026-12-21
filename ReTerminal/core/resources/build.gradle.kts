plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.rk.resources"
    compileSdk = 37

    lint.disable += "MissingTranslation"

    defaultConfig {
        minSdk = 24
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
