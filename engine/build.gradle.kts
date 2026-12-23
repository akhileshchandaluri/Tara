plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    implementation(libs.coroutines.core)
    api(libs.serialization.json)
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
}

tasks.withType<Test>().configureEach {
    maxParallelForks = 3
    // The made-up phone of the tests is in India, wherever they run.
    systemProperty("user.timezone", "Asia/Kolkata")
    // Another typeface for the chess pieces: gradle :engine:test -Pfont=path/to/some.ttf
    providers.gradleProperty("font").orNull?.let { systemProperty("tara.font", it) }
    testLogging { events("failed", "standard_out"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}

/** Tara's real prompts on the real service, through the relay on this computer. See Trial. */
tasks.register<JavaExec>("trial") {
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("dev.tara.engine.Trial")
    args(providers.gradleProperty("in").getOrElse(""), providers.gradleProperty("out").getOrElse(""), providers.gradleProperty("models").getOrElse("auto/chat:free"))
}

/** gradle :engine:explore -Pin=phrases.txt -Pout=read.txt */
tasks.register<JavaExec>("explore") {
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("dev.tara.engine.Explore")
    args(providers.gradleProperty("in").getOrElse(""), providers.gradleProperty("out").getOrElse(""))
}
