import java.util.Properties
plugins { id("com.android.application"); id("org.jetbrains.kotlin.plugin.compose") }
fun props(name: String) = Properties().apply { rootProject.file(name).takeIf { it.exists() }?.inputStream()?.use { load(it) } }
val ks = props("keystore.properties")          // 없으면 디버그 키로 서명한다
val modelServer = props("local.properties").getProperty("model.server",
    "https://huggingface.co/Tommyksjw82/DreamLite2-mobile-android-onnx/resolve/main/DreamLite2-android-model-v1.bin")   // 앱에 미리 채울 모델 주소
android {
    namespace = "dev.dreamlite.studio"
    compileSdk = 37
    defaultConfig {
        applicationId = "dev.dreamlite.studio"
        minSdk = 29
        targetSdk = 36
        versionCode = 3
        versionName = "1.0.0"
        buildConfigField("String", "MODEL_SERVER", "\"$modelServer\"")
        ndk { abiFilters += "arm64-v8a" }
    }
    if (ks.containsKey("password")) signingConfigs { create("release") { storeFile = rootProject.file("release.jks"); storePassword = ks.getProperty("password"); keyAlias = "app"; keyPassword = ks.getProperty("password") } }
    buildTypes { release { isMinifyEnabled = false; signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug") } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    buildFeatures { compose = true; buildConfig = true }
    packaging { jniLibs { useLegacyPackaging = true } }
}
dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.32.0")
    implementation("com.google.mlkit:translate:17.0.3")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
