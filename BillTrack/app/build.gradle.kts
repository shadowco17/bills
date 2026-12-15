val buildNum = (project.findProperty("buildNum") as String?)?.toIntOrNull() ?: 3

// Android only installs a higher version code over a lower one. Normal builds use buildNum * 10;
// the "go back" build of the previous version uses (newest * 10 + 1), so it installs over the newest and keeps the data.
val verCode = (project.findProperty("verCode") as String?)?.toIntOrNull() ?: (buildNum * 10)

plugins { id("com.android.application") }

android {
    namespace = "com.shadow.billtrack"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.shadow.billtrack"
        minSdk = 26
        targetSdk = 36
        versionCode = verCode
        versionName = "1.$buildNum"
    }

    buildFeatures { buildConfig = true }

    // Two versions of the app from the same code:
    //  github = the APK on GitHub releases, updates itself
    //  play   = the Google Play bundle; Play handles updates, so no self-updater or install permission
    flavorDimensions += "store"
    productFlavors {
        create("github") { dimension = "store"; buildConfigField("boolean", "SELF_UPDATE", "true") }
        create("play")   { dimension = "store"; buildConfigField("boolean", "SELF_UPDATE", "false") }
    }

    // Fixed key so new builds install over old ones without wiping your data
    signingConfigs {
        getByName("debug") {
            storeFile = file("billtrack.keystore")
            storePassword = "billtrack"
            keyAlias = "billtrack"
            keyPassword = "billtrack"
        }
        create("release") {
            storeFile = file("billtrack.keystore")
            storePassword = "billtrack"
            keyAlias = "billtrack"
            keyPassword = "billtrack"
        }
    }

    // Optimized build: smaller and faster, signed with the same key so it updates over older versions
    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    // Google's barcode scanner screen (uses Play services; no camera permission needed)
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")
}
