plugins { id("com.android.application") }

android {
    namespace = "com.shadow.billtrack"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.shadow.billtrack"
        minSdk = 26
        targetSdk = 34
        versionCode = 2
        versionName = "0.2"
    }

    // Fixed key so new builds install over old ones without wiping your data
    signingConfigs {
        getByName("debug") {
            storeFile = file("billtrack.keystore")
            storePassword = "billtrack"
            keyAlias = "billtrack"
            keyPassword = "billtrack"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
