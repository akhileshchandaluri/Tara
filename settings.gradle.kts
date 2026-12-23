pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "Tara"
include(":engine", ":app")
// Small pretend apps for testing Tara: games, a shop, a sign-in page, a chat. Never part of Tara herself.
include(":playground")
