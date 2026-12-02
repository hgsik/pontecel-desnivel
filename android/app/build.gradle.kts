import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Chave de assinatura fica fora do git (android/keystore.properties aponta para o .jks).
val chave = Properties().apply {
    val arquivo = rootProject.file("keystore.properties")
    if (arquivo.exists()) arquivo.inputStream().use { load(it) }
}

// A página do app é a mesma do site: copia os arquivos da raiz do repositório para dentro do APK.
val pastaSite = rootProject.projectDir.parentFile
val assetsGerados = layout.buildDirectory.dir("gerado/assets")
val copiarSite by tasks.registering(Sync::class) {
    from(pastaSite) {
        include("*.html", "*.json", "*.png")
    }
    into(assetsGerados.map { it.dir("web") })
}

android {
    namespace = "br.pontecel.desnivel"
    compileSdk = 35

    defaultConfig {
        applicationId = "br.pontecel.desnivel"
        minSdk = 26
        targetSdk = 35
        versionCode = 4
        versionName = "1.3"
    }

    sourceSets["main"].assets.srcDir(assetsGerados)

    signingConfigs {
        create("release") {
            if (chave.isNotEmpty()) {
                storeFile = file(chave.getProperty("storeFile"))
                storePassword = chave.getProperty("storePassword")
                keyAlias = chave.getProperty("keyAlias")
                keyPassword = chave.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

tasks.named("preBuild") { dependsOn(copiarSite) }

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.webkit:webkit:1.12.1")
}
