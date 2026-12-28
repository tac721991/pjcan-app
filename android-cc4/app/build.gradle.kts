plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "ru.tac721991.pjcancc4"
    compileSdk = 35

    defaultConfig {
        applicationId = "ru.tac721991.pjcancc4"
        minSdk = 23
        targetSdk = 34
        versionCode = 23
        versionName = "0.7.4"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies { testImplementation("junit:junit:4.13.2") }

