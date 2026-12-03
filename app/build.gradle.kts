plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "com.umid.alarm"
    compileSdk = 34
    defaultConfig { applicationId = "com.umid.alarm"; minSdk = 29; targetSdk = 34; versionCode = 3; versionName = "2.0" }
    // Фиксированный ключ: каждая сборка (в т.ч. из GitHub Actions) ставится поверх предыдущей без удаления приложения.
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"; keyAlias = "androiddebugkey"; keyPassword = "android"
        }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
