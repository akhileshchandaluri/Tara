import java.net.URI
import java.security.MessageDigest
import java.util.Properties
import javax.inject.Inject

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
        versionCode = 17
        versionName = "0.10.0"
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
    // Her ear is read straight from the APK, so it isn't packed. The code that runs it is.
    androidResources { noCompress += "onnx" }
    packaging { jniLibs { useLegacyPackaging = true }; resources.excludes += setOf("META-INF/*.kotlin_module", "META-INF/{AL2.0,LGPL2.1}", "DebugProbesKt.bin", "kotlin/**") }
    lint { abortOnError = true; checkReleaseBuilds = false }
}

/**
 * The speech model: 70 MB, so it is fetched once and not kept in the repository. It is the English community model of
 * Kroko ASR by Banafo (CC BY-SA 4.0), packed by the sherpa-onnx project. tools/ear says how its small parts were made.
 */
abstract class FetchEar @Inject constructor(private val files: ArchiveOperations, private val disk: FileSystemOperations) : DefaultTask() {
    @get:Input abstract val from: Property<String>
    @get:Input abstract val sha: Property<String>
    @get:Internal abstract val kept: RegularFileProperty
    @get:OutputDirectory abstract val into: DirectoryProperty
    private fun sum(f: File) = MessageDigest.getInstance("SHA-256").let { d -> f.inputStream().use { s -> val b = ByteArray(1 shl 16); while (true) { val n = s.read(b); if (n < 0) break; d.update(b, 0, n) } }; d.digest().joinToString("") { "%02x".format(it) } }
    @TaskAction fun fetch() {
        val pack = kept.get().asFile
        if (!pack.exists() || sum(pack) != sha.get()) { pack.parentFile.mkdirs(); logger.lifecycle("Fetching her ear, 57 MB, once"); URI(from.get()).toURL().openStream().use { s -> pack.outputStream().use(s::copyTo) } }
        check(sum(pack) == sha.get()) { "The speech model is not the one that was tested." }
        disk.sync { from(files.tarTree(files.bzip2(pack))) { include("*/encoder.onnx"); eachFile { path = "ear.onnx" }; includeEmptyDirs = false }; into(this@FetchEar.into) }
    }
}
val fetchEar = tasks.register<FetchEar>("fetchEar") {
    from = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-streaming-zipformer-en-kroko-2025-08-06.tar.bz2"
    sha = "c8676e5ff9ac2a85296e53ee0fd4d5fb1db6770e7a7647166eeafe349ade6834"
    kept = File(gradle.gradleUserHomeDir, "tara/ear-kroko-2025-08-06.tar.bz2")
    into = layout.buildDirectory.dir("ear")
}
androidComponents {
    onVariants { v ->
        v.sources.assets?.addGeneratedSourceDirectory(fetchEar, FetchEar::into)
        // Phones with a 32-bit system can install her, but her ear would be too slow there, so they listen with Android's own.
        v.packaging.jniLibs.excludes.addAll("**/armeabi-v7a/libonnxruntime.so", "**/x86/libonnxruntime.so")
        if (v.buildType == "release") v.packaging.jniLibs.excludes.add("**/x86_64/libonnxruntime.so")
    }
}

dependencies {
    implementation(project(":engine"))
    implementation(libs.onnx)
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
