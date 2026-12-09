plugins {
    id("com.android.application") version "8.13.2" apply false
    id("org.jetbrains.kotlin.android") version "2.2.10" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.10" apply false
}

// La compilación va fuera de Documentos: iCloud crea copias "archivo 2" que rompen el build.
allprojects {
    layout.buildDirectory.set(file("${System.getProperty("user.home")}/Library/Developer/VigenteDOC-Android/${project.name}"))
}
