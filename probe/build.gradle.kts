plugins { id("com.android.application") }

android {
    namespace = "app.yingjian.android.probe"
    compileSdk = 36
    sourceSets.getByName("main").assets.directories.add(rootDir.resolve("../yingjian-core/docs/p1.1/controls").absolutePath)
    defaultConfig {
        applicationId = "app.yingjian.android.probe"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(files(rootDir.resolve("../yingjian-core/dist/android/yingjian-core.aar")))
    implementation("net.java.dev.jna:jna:5.17.0@aar")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("com.google.mlkit:text-recognition-chinese:16.0.1")
    implementation("com.google.mlkit:barcode-scanning:17.3.0")
    implementation("org.maplibre.gl:android-sdk:13.8.0")
}
