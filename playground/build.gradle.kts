plugins {
    alias(libs.plugins.android)
    alias(libs.plugins.kotlin.android)
}

/**
 * Pretend apps that Tara is tested on: games drawn on a canvas, a shop with a checkout, a sign-in page, a chat with a
 * trap in it, and places a picture can be shared to. Each flavor installs as an app of its own. Nothing here is part of Tara.
 */
android {
    namespace = "dev.tara.playground"
    compileSdk = 35
    defaultConfig { minSdk = 28; targetSdk = 35; versionCode = 1; versionName = "1.0" }
    flavorDimensions += "app"
    productFlavors {
        create("chess") { applicationId = "dev.tara.playground.chess"; manifestPlaceholders["home"] = ".ChessHome"; manifestPlaceholders["name"] = "Chess Club" }
        create("shop") { applicationId = "dev.tara.playground.shop"; manifestPlaceholders["home"] = ".ShopHome"; manifestPlaceholders["name"] = "Snack Shop" }
        create("bazaar") { applicationId = "dev.tara.playground.bazaar"; manifestPlaceholders["home"] = ".ShopHome"; manifestPlaceholders["name"] = "Bazaar" }
        create("cinema") { applicationId = "dev.tara.playground.cinema"; manifestPlaceholders["home"] = ".CinemaHome"; manifestPlaceholders["name"] = "Show Time" }
        create("food") { applicationId = "dev.tara.playground.food"; manifestPlaceholders["home"] = ".FoodHome"; manifestPlaceholders["name"] = "Tiffin" }
        create("work") { applicationId = "dev.tara.playground.work"; manifestPlaceholders["home"] = ".WorkHome"; manifestPlaceholders["name"] = "Linkup" }
        create("pix") { applicationId = "dev.tara.playground.pix"; manifestPlaceholders["home"] = ".PixHome"; manifestPlaceholders["name"] = "Pixgram" }
        create("chat") { applicationId = "dev.tara.playground.chat"; manifestPlaceholders["home"] = ".ChatHome"; manifestPlaceholders["name"] = "Chatty" }
        create("more") { applicationId = "dev.tara.playground.more"; manifestPlaceholders["home"] = ".MoreHome"; manifestPlaceholders["name"] = "Playground" }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}

dependencies { implementation(project(":engine")) }
