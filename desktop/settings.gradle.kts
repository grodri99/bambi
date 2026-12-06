// Proyecto aparte del APK de Android: la versión de Mac se compila por separado y no puede afectar al APK.
pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
        google()
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
        google()
    }
}

rootProject.name = "bambi-desktop"
