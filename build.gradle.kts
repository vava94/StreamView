plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.catanddev.streamview"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        // Android 9 (API 28) — минимальная поддерживаемая версия
        minSdk = 28

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

}

dependencies {
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.core.ktx)
    implementation(libs.material)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
}