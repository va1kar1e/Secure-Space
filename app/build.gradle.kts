plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose)
}

android {
    namespace = "com.siwanonts.securespace"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.siwanonts.securespace"
        minSdk = 29
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }
    // เซ็นรีลีสด้วย keystore ผ่านตัวแปรสภาพแวดล้อม (ไม่เก็บรหัสผ่านใน repo)
    // SS_KS_FILE, SS_KS_ALIAS, SS_KS_PASS (รหัสผ่านคีย์ใช้ค่าเดียวกับ keystore ถ้าไม่ตั้ง SS_KEY_PASS)
    signingConfigs {
        if (System.getenv("SS_KS_FILE") != null) create("release") {
            storeFile = file(System.getenv("SS_KS_FILE"))
            storePassword = System.getenv("SS_KS_PASS")
            keyAlias = System.getenv("SS_KS_ALIAS")
            keyPassword = System.getenv("SS_KEY_PASS") ?: System.getenv("SS_KS_PASS")
        }
    }
    buildTypes {
        release {
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
    }
    buildFeatures { compose = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.icons)
    implementation(libs.activity.compose)
    implementation(libs.documentfile)
}
