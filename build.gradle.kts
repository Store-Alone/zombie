plugins {
    java
}

group = "id.zombieapocalypse"
version = "1.0.0"

repositories {
    mavenCentral()
    // Repositori resmi PaperMC (tempat paper-api berada)
    maven("https://repo.papermc.io/repository/maven-public/")
}

dependencies {
    // [RISIKO API] Versi persis sesuai permintaan. Jika Gradle tidak menemukannya,
    // coba "26.3.build.+" (otomatis memakai build terbaru) atau cek versi terbaru di
    // https://repo.papermc.io/service/rest/repository/browse/maven-public/io/papermc/paper/paper-api/
    compileOnly("io.papermc.paper:paper-api:26.3.build.259-stable")
}

// Paper 26.x membutuhkan Java 25. Build ini memakai JDK 25 yang sedang aktif (JAVA_HOME).
tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(25)
}

tasks.processResources {
    val props = mapOf("version" to project.version.toString())
    inputs.properties(props)
    filteringCharset = "UTF-8"
    // Mengisi ${version} di plugin.yml dengan versi proyek
    filesMatching("plugin.yml") {
        expand(props)
    }
}
