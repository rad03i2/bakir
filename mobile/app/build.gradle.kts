import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.bakir.makhzan"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.bakir.makhzan"
        minSdk = 29
        targetSdk = 35
        versionCode = 26
        versionName = "0.9.12"
    }

    // مفتاح تجريبي لتثبيت الـ APK مباشرة (نفس مفتاح الإصدار القديم فيُثبَّت فوقه وتبقى البيانات).
    // للنشر العام أنشئ مفتاحاً خاصاً بك.
    signingConfigs {
        val standardDebug = getByName("debug")
        create("sideload") {
            storeFile = file("sideload.keystore")
            storePassword = standardDebug.storePassword
            keyAlias = standardDebug.keyAlias
            keyPassword = standardDebug.keyPassword
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("sideload")
            isMinifyEnabled = false
        }
        debug {
            signingConfig = signingConfigs.getByName("sideload")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures { compose = true; buildConfig = true }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
            // يسمح لـ Roborazzi بكتابة لقطات الشاشة أثناء الاختبار
            all { it.systemProperty("roborazzi.test.record", "true") }
        }
    }
    lint { checkReleaseBuilds = false }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    implementation(project(":shared"))
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
}
