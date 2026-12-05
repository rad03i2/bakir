import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        allWarningsAsErrors.set(true)
    }
}

dependencies {
    api(libs.kotlinx.serialization.json)
    api(libs.kotlinx.coroutines.core)
    testImplementation(kotlin("test"))
    testImplementation(libs.kotlinx.coroutines.test)
}

tasks.test {
    useJUnitPlatform()
    // المتجهات الذهبية المشتركة مع تطبيق ويندوز
    systemProperty("vectors.path", rootProject.file("../spec/vectors.json").absolutePath)
    // ملفات الأصوات المولَّدة (design/sounds/wav): يفحص الاختبار أن كل مفتاح SoundCue له ملف بمدة مطابقة
    systemProperty("sounds.dir", rootProject.file("../design/sounds/wav").absolutePath)
    testLogging { events("failed"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}
