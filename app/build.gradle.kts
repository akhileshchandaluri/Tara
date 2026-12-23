import java.util.Properties

plugins {
    alias(libs.plugins.android)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "dev.tara.app"
    compileSdk = 35

    defaultConfig {
        // Kept from 0.4.0 so an installed copy updates in place and keeps its routines.
        applicationId = "dev.tara.pocket"
        minSdk = 28
        targetSdk = 35
        versionCode = 12
        versionName = "1.2.0"
        // Where Tara looks for new versions of herself. A fork puts its own repository here.
        buildConfigField("String", "REPO", "\"akhileshchandaluri/Tara\"")
    }

    // The key of whoever builds this. keystore.properties stays outside version control, and keystore.example.properties
    // shows what goes in. Without it the build still works, but Android won't let the APK replace one signed by someone else.
    val own = rootProject.file("keystore.properties").takeIf { it.exists() }?.let { f -> Properties().apply { f.inputStream().use(::load) } }
    signingConfigs {
        if (own != null) create("tara") {
            storeFile = rootProject.file(own.getProperty("file")); storePassword = own.getProperty("password")
            keyAlias = own.getProperty("alias"); keyPassword = own.getProperty("password")
        }
    }
    val sign = signingConfigs.getByName(if (own != null) "tara" else "debug")

    buildTypes {
        debug { signingConfig = sign }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = sign
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro", "proguard-quiet.pro")
        }
        // The finished app plus the remote control for tests. For measuring, and for trying what shrinking may have broken. Never given to anyone.
        create("trial") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
            proguardFiles.clear(); proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    sourceSets.getByName("trial") { kotlin.srcDir("src/debug/kotlin"); manifest.srcFile("src/debug/AndroidManifest.xml") }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
    packaging { resources.excludes += setOf("META-INF/*.kotlin_module", "META-INF/{AL2.0,LGPL2.1}", "DebugProbesKt.bin", "kotlin/**") }
    lint { abortOnError = true; checkReleaseBuilds = false }
}

dependencies {
    implementation(project(":engine"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.animation)
    implementation(libs.compose.preview)
    debugImplementation(libs.compose.tooling)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime)
    implementation(libs.lifecycle.service)
    implementation(libs.core.ktx)
    implementation(libs.shapes)
    implementation(libs.profileinstaller)
    implementation(libs.coroutines.android)
    implementation(libs.serialization.json)
    implementation(libs.okhttp)
}
