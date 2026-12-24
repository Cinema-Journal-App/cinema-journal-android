plugins { id("com.android.application") }

android {
    namespace = "app.yingjian.android.sender"
    compileSdk = 36
    sourceSets.getByName("main").assets.directories.add(rootDir.resolve("../yingjian-core/docs/p1.1/controls").absolutePath)
    defaultConfig {
        applicationId = "app.yingjian.android.sender"
        minSdk = 24
        targetSdk = 36
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.17.0")
}
