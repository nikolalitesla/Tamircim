import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Supabase bağlantı bilgileri: önce local.properties (Git'e eklenmez),
// yoksa ortam değişkenleri okunur. Gerçek anahtarlar kaynak kodda tutulmaz.
// providers.fileContents kullanılması, configuration cache açıkken dosya
// değişikliğinin doğru şekilde algılanmasını sağlar.
val localPropertiesText = providers.fileContents(
    rootProject.layout.projectDirectory.file("local.properties")
).asText.orNull

val localProperties = Properties().apply {
    localPropertiesText?.let { load(it.reader()) }
}

fun configurationValue(propertyName: String, environmentName: String): String =
    localProperties.getProperty(propertyName)?.trim()
        ?: System.getenv(environmentName)?.trim()
        ?: ""

fun String.asBuildConfigString(): String =
    "\"" + replace("\\", "\\\\").replace("\"", "\\\"") + "\""

val supabaseUrl = configurationValue("SUPABASE_URL", "SUPABASE_URL")
val supabaseAnonKey = configurationValue("SUPABASE_ANON_KEY", "SUPABASE_ANON_KEY")

android {
    namespace = "com.tamircim.app"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.tamircim.app"
        minSdk = 24
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Yalnızca herkese açık anon/publishable anahtar. service_role anahtarı
        // hiçbir koşulda Android uygulamasına konulmamalıdır.
        buildConfigField("String", "SUPABASE_URL", supabaseUrl.asBuildConfigString())
        buildConfigField("String", "SUPABASE_ANON_KEY", supabaseAnonKey.asBuildConfigString())
    }

    buildTypes {
        release {
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
        // supabase-kt minSdk 26 varsayar; 26 altındaki cihazlar için desugaring.
        isCoreLibraryDesugaringEnabled = true
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.supabase.auth)
    implementation(libs.supabase.postgrest)
    implementation(libs.supabase.storage)
    implementation(libs.ktor.client.okhttp)
    coreLibraryDesugaring(libs.desugar.jdk.libs)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}