plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

fun prop(name: String, default: String = ""): String =
    (project.findProperty(name) as String?) ?: System.getenv(name) ?: default

// Google's official sample/test IDs: used for debug builds and as the manifest placeholder fallback.
val testAppId = "ca-app-pub-3940256099942544~3347511713"
val testBanner = "ca-app-pub-3940256099942544/9214589741"
val testInterstitial = "ca-app-pub-3940256099942544/1033173712"
val testRewarded = "ca-app-pub-3940256099942544/5224354917"

android {
    namespace = "com.dhiva404.textra"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.dhiva404.textra"
        minSdk = 26
        targetSdk = 35
        versionCode = 3
        versionName = "1.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Play Billing product IDs (configure in gradle.properties / env / GitHub Secrets).
        buildConfigField("String", "PRO_MONTHLY_ID", "\"${prop("TEXTRA_PRO_MONTHLY_ID", "textra_pro_monthly")}\"")
        // Premium tiers: Starter (1 month sub), Plus (3 month sub), Elite (one-time permanent in-app product).
        buildConfigField("String", "STARTER_ID", "\"${prop("TEXTRA_STARTER_ID", "textra_starter")}\"")
        buildConfigField("String", "PLUS_ID", "\"${prop("TEXTRA_PLUS_ID", "textra_plus")}\"")
        buildConfigField("String", "ELITE_ID", "\"${prop("TEXTRA_ELITE_ID", "textra_elite")}\"")
        buildConfigField("String", "PRO_YEARLY_ID", "\"${prop("TEXTRA_PRO_YEARLY_ID", "textra_pro_yearly")}\"")
        // Optional Play Console licensing public key (base64) enabling local signature verification.
        buildConfigField("String", "BILLING_PUBLIC_KEY", "\"${prop("TEXTRA_BILLING_PUBLIC_KEY")}\"")
    }

    signingConfigs {
        create("release") {
            val ks = System.getenv("KEYSTORE_PATH")
            if (ks != null) {
                storeFile = file(ks)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            manifestPlaceholders["admobAppId"] = testAppId
            buildConfigField("String", "ADMOB_BANNER_ID", "\"$testBanner\"")
            buildConfigField("String", "ADMOB_INTERSTITIAL_ID", "\"$testInterstitial\"")
            buildConfigField("String", "ADMOB_REWARDED_ID", "\"$testRewarded\"")
            // Debug-only local entitlement toggle (Settings). Always false in release.
            buildConfigField("boolean", "ALLOW_DEBUG_ENTITLEMENT", "true")
        }
        release {
            // Production ids come from Gradle properties / env (GitHub Secrets). Blank unit id => that ad format is disabled.
            // The app id falls back to Google's sample id only so the SDK can start; no ads are requested without unit ids.
            manifestPlaceholders["admobAppId"] = prop("ADMOB_APP_ID", testAppId)
            buildConfigField("String", "ADMOB_BANNER_ID", "\"${prop("ADMOB_BANNER_ID")}\"")
            buildConfigField("String", "ADMOB_INTERSTITIAL_ID", "\"${prop("ADMOB_INTERSTITIAL_ID")}\"")
            buildConfigField("String", "ADMOB_REWARDED_ID", "\"${prop("ADMOB_REWARDED_ID")}\"")
            buildConfigField("boolean", "ALLOW_DEBUG_ENTITLEMENT", "false")
            isMinifyEnabled = prop("textra.minify", "false").toBoolean()
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (System.getenv("KEYSTORE_PATH") != null) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true; aidl = true }
    testOptions { unitTests.isReturnDefaultValues = true }
}

dependencies {
    // Compile-time stubs for hidden framework classes (InputChannel, InputEventReceiver) used by InputService. compileOnly: not packaged,
    // the real framework classes are used at runtime (the service runs in the Shizuku shell process).
    compileOnly(files("libs/hidden-api-stubs.jar"))
    val composeBom = platform("androidx.compose:compose-bom:2024.09.00")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.navigation:navigation-compose:2.8.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")

    implementation("androidx.datastore:datastore-preferences:1.1.1")

    // Play Billing + AdMob (+ UMP consent)
    implementation("com.android.billingclient:billing-ktx:7.1.1")
    implementation("com.google.android.gms:play-services-ads:23.3.0")
    implementation("com.google.android.ump:user-messaging-platform:3.0.0")

    // Shizuku (official API) + hidden-API exemption used only inside the Shizuku-launched user service.
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    implementation("org.lsposed.hiddenapibypass:hiddenapibypass:4.3")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")
    testImplementation("org.json:json:20240303")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.room:room-testing:2.6.1")
}
