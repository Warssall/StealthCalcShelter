// Refugio — mensajería privada E2EE (AGPL-3.0-only)
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "Refugio"
include(":app")
// Calculadora StealthCalcShelter (Apache-2.0) como módulo independiente.
// También se puede compilar por separado sin red: stealthcalc/tools/build.sh
include(":stealthcalc")
