import java.util.Base64
plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }

val gameId = (project.findProperty("gameId") as String?) ?: "id.virelia"
val gameName = (project.findProperty("gameName") as String?) ?: "Virelia"

android {
    namespace = "id.virelia"
    compileSdk = 35
    defaultConfig {
        applicationId = gameId
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "1.1.0"
        resValue("string", "app_name", gameName)
    }
    signingConfigs {
        create("release") {
            val b64 = System.getenv("KEYSTORE_B64")
            if (!b64.isNullOrBlank()) {
                val f = layout.buildDirectory.file("release.jks").get().asFile
                f.parentFile.mkdirs(); f.writeBytes(Base64.getDecoder().decode(b64.trim()))
                storeFile = f; storePassword = System.getenv("KEYSTORE_PASSWORD"); keyAlias = System.getenv("KEY_ALIAS"); keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            if (!System.getenv("KEYSTORE_B64").isNullOrBlank()) signingConfig = signingConfigs.getByName("release")
        }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    sourceSets["main"].java.srcDirs("src/main/kotlin")
    androidResources { noCompress += listOf("png", "json") }
}
