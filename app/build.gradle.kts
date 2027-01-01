plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

val core = rootDir.resolve("../yingjian-core")
val yingjianResFolder = layout.buildDirectory.dir("generated/yingjian")
val prepareResources = tasks.register<Sync>("prepareResources") {
    from(core.resolve("demos/android/common/OkHttpTransport.kt")) { into("kotlin") }
    from(core.resolve("assets")) {
        include("tokens.json", "logos/*", "actions/*", "maps/*")
        into("assets")
    }
    from(core.resolve("assets/icon/AppIcon.png")) {
        rename { "yingjian.png" }
        into("res/mipmap-nodpi")
    }
    into(yingjianResFolder)
}
tasks.named("preBuild") { dependsOn(prepareResources) }

android {
    namespace = "app.yingjian.android"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        applicationId = "app.yingjian.android"
        minSdk = 24
        targetSdk = 36
        versionCode = 29
        versionName = "0.2.21"
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        create("preview") {
            initWith(getByName("release"))
            applicationIdSuffix = ".research"
            versionNameSuffix = "-cinema"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
        create("benchmark") {
            initWith(getByName("release"))
            applicationIdSuffix = ".benchmark"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
        create("uitest") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".uitest"
            matchingFallbacks += "debug"
        }
    }
    testBuildType = "uitest"
    buildFeatures { compose = true; buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    for (variant in listOf("debug", "release", "preview", "benchmark")) {
        sourceSets.getByName(variant).kotlin.directories.add("src/online/kotlin")
    }
    sourceSets.getByName("benchmark").assets.directories.add(layout.buildDirectory.dir("benchmarkAssets").get().asFile.absolutePath)
    sourceSets.getByName("uitest").assets.directories.add(core.resolve("fixtures/discovery").absolutePath)
    sourceSets.getByName("main") {
        kotlin.directories.add(yingjianResFolder.get().dir("kotlin").asFile.absolutePath)
        assets.directories.add(yingjianResFolder.get().dir("assets").asFile.absolutePath)
        res.directories.add(yingjianResFolder.get().dir("res").asFile.absolutePath)
    }
    sourceSets.getByName("androidTest").assets.directories.apply {
        add(core.resolve("docs/p1").absolutePath)
        add(core.resolve("docs/p1.1/controls").absolutePath)
        add(core.resolve("fixtures").absolutePath)
    }
}

androidComponents {
    beforeVariants(selector().withBuildType("debug")) {
        it.hostTests.getValue(com.android.build.api.variant.HostTestBuilder.UNIT_TEST_TYPE).enable = true
    }
}

dependencies {
    implementation(files(core.resolve("dist/android/yingjian-core.aar")))
    implementation("net.java.dev.jna:jna:5.17.0@aar")
    implementation("com.google.crypto.tink:tink-android:1.24.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    val bom = platform("androidx.compose:compose-bom:2026.12.00")
    implementation(bom)
    implementation("dev.chrisbanes.haze:haze-blur:2.3.0")
    implementation("androidx.activity:activity-compose:1.12.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.navigation3:navigation3-ui:1.0.1")
    implementation("androidx.navigationevent:navigationevent-compose:1.0.2")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core:1.7.8")
    implementation("org.maplibre.gl:android-sdk:13.8.0")
    implementation("com.caverock:androidsvg-aar:1.4")
    implementation("com.google.mlkit:text-recognition-chinese:16.0.1")
    implementation("com.google.mlkit:barcode-scanning:17.3.0")
    implementation("androidx.exifinterface:exifinterface:1.4.1")
    implementation("androidx.camera:camera-camera2:1.5.3")
    implementation("androidx.camera:camera-lifecycle:1.5.3")
    implementation("androidx.camera:camera-view:1.5.3")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
    androidTestImplementation(bom)
    androidTestImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    // Android 17 (API 37) 移除了 InputManager.getInstance()，Espresso 3.8 起改用 getSystemService。
    androidTestImplementation("androidx.test.espresso:espresso-core:3.8.0-alpha04")
    androidTestImplementation("androidx.test.espresso:espresso-idling-resource:3.8.0-alpha04")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
}
