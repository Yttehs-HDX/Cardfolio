import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.multiplatform")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose")
    id("com.google.devtools.ksp")
}
val keystoreProperties = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}
fun signingValue(name: String): String? {
    keystoreProperties.getProperty(name)?.takeIf { it.isNotBlank() }?.let { return it }
    val environmentName = when (name) {
        "storeFile" -> "CARDFOLIO_RELEASE_STORE_FILE"
        "storePassword" -> "CARDFOLIO_RELEASE_STORE_PASSWORD"
        "keyAlias" -> "CARDFOLIO_RELEASE_KEY_ALIAS"
        "keyPassword" -> "CARDFOLIO_RELEASE_KEY_PASSWORD"
        else -> return null
    }
    return System.getenv(environmentName)?.takeIf { it.isNotBlank() }
}
val releaseSigning = listOf("storeFile", "storePassword", "keyAlias", "keyPassword").all { signingValue(it) != null }
val releaseVersionName = providers.gradleProperty("cardfolioVersionName").orNull ?: "0.1.0"
val releaseVersionCode = providers.gradleProperty("cardfolioVersionCode").orNull?.let {
    requireNotNull(it.toIntOrNull()) { "cardfolioVersionCode must be an integer, got '$it'" }
} ?: 1
// CI passes -PcardfolioAbiSplits=true; local debug and test builds keep single APKs.
val abiSplits = providers.gradleProperty("cardfolioAbiSplits").orNull == "true"
val skipReleaseLint = providers.gradleProperty("cardfolioSkipReleaseLint").orNull == "true"
val deviceCheck = providers.gradleProperty("cardfolioDeviceCheck").orNull == "true"
val restoreCheck = providers.gradleProperty("cardfolioRestoreCheck").orNull == "true"
val scopedRestoreTest = providers.gradleProperty("cardfolioScopedRestoreTest").orNull == "true"
// The Wheel asks the window for 90 Hz. Override with -PcardfolioWheelFrameRateCap=<hz>; 0 opts out.
val wheelFrameRateCap = providers.gradleProperty("cardfolioWheelFrameRateCap").orNull?.toIntOrNull() ?: 90
require(!deviceCheck || !restoreCheck) { "Choose exactly one isolated device variant" }
require(!scopedRestoreTest || deviceCheck) { "Scoped restore tests require the devicecheck variant" }
kotlin {
    jvmToolchain(17)
    compilerOptions {
        optIn.addAll(
            "kotlin.time.ExperimentalTime",
            "kotlinx.cinterop.ExperimentalForeignApi",
            "kotlinx.cinterop.BetaInteropApi",
            "kotlin.experimental.ExperimentalNativeApi",
        )
    }
    androidTarget()
    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonMain.dependencies {
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            implementation(compose.materialIconsExtended)
            implementation("sh.calvin.reorderable:reorderable:2.5.0")
            implementation(compose.components.resources)
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
            implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")
            implementation("org.jetbrains.kotlinx:kotlinx-datetime:0.7.1")
            implementation("com.squareup.okio:okio:3.10.2")
            implementation("com.ionspin.kotlin:bignum:0.3.10")
            implementation("com.benasher44:uuid:0.8.4")
            implementation("androidx.sqlite:sqlite-bundled:2.5.1")
            implementation("io.ktor:ktor-client-core:3.1.3")
            implementation("androidx.room:room-runtime:2.7.2")
            implementation("androidx.datastore:datastore-preferences:1.1.7")
            implementation("io.coil-kt.coil3:coil-compose:3.2.0")
            implementation("org.jetbrains.androidx.lifecycle:lifecycle-runtime-compose:2.9.1")
            implementation("org.jetbrains.androidx.lifecycle:lifecycle-viewmodel-compose:2.9.1")
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
        androidMain.dependencies {
            implementation("io.ktor:ktor-client-okhttp:3.1.3")
            implementation("androidx.activity:activity-compose:1.10.1")
            implementation("androidx.compose.ui:ui-tooling-preview")
            implementation("androidx.lifecycle:lifecycle-viewmodel-savedstate:2.9.1")
        }
        iosMain.dependencies {
            implementation("io.ktor:ktor-client-darwin:3.1.3")
        }
        androidUnitTest.dependencies {
            implementation("junit:junit:4.13.2")
            implementation("com.squareup.okhttp3:mockwebserver:4.12.0")
            implementation("com.squareup.okhttp3:okhttp:4.12.0")
            implementation("com.google.code.gson:gson:2.11.0")
        }
    }

    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.binaries.framework {
            linkerOpts.add("-lsqlite3")
            baseName = "Cardfolio"
            isStatic = true
        }
    }
}
compose.resources {
    packageOfResClass = "com.shettydev.cardfolio.resources"
    publicResClass = true
}

android {
    namespace = "com.shettydev.cardfolio"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.shettydev.cardfolio"
        testApplicationId = when { restoreCheck -> "com.shettydev.cardfolio.restorecheck.test"; deviceCheck -> "com.shettydev.cardfolio.safetycheck.test"; else -> "com.shettydev.cardfolio.sandbox.test" }
        minSdk = 26
        targetSdk = 36
        versionCode = releaseVersionCode
        versionName = releaseVersionName
        testInstrumentationRunner = when { restoreCheck -> "com.shettydev.cardfolio.FreshRestoreTestRunner"; scopedRestoreTest -> "com.shettydev.cardfolio.ScopedRestoreTestRunner"; else -> "com.shettydev.cardfolio.SandboxTestRunner" }
        buildConfigField("int", "WHEEL_FRAME_RATE_CAP", wheelFrameRateCap.toString())
    }
    buildFeatures { compose = true; buildConfig = true }
    if (abiSplits) {
        splits {
            abi {
                isEnable = true
                reset()
                include("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
                isUniversalApk = true
            }
        }
    }
    signingConfigs {
        if (releaseSigning) {
            create("release") {
                storeFile = rootProject.file(requireNotNull(signingValue("storeFile")))
                storePassword = signingValue("storePassword")
                keyAlias = signingValue("keyAlias")
                keyPassword = signingValue("keyPassword")
            }
        }
    }
    buildTypes {
        release {
            if (releaseSigning) signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        create("sandbox") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".sandbox"
            matchingFallbacks += listOf("debug")
        }
        create("devicecheck") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".safetycheck"
            matchingFallbacks += listOf("debug")
        }
        create("restorecheck") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".restorecheck"
            matchingFallbacks += listOf("debug")
        }
    }
    testBuildType = when { restoreCheck -> "restorecheck"; deviceCheck -> "devicecheck"; else -> "sandbox" }
    sourceSets.getByName("androidTest").assets.srcDir("$projectDir/schemas")
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    bundle { language { enableSplit = false } }
    lint { checkReleaseBuilds = !skipReleaseLint }
}
gradle.taskGraph.whenReady {
    if (allTasks.any { it.name.startsWith("connected") && it.name.endsWith("AndroidTest") }) {
        throw GradleException("Connected tests are disabled. Use the isolated sandbox test procedure.")
    }
}
ksp { arg("room.schemaLocation", "$projectDir/schemas") }
dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.06.01")
    androidTestImplementation(composeBom)
    add("kspAndroid", "androidx.room:room-compiler:2.7.2")
    add("kspIosArm64", "androidx.room:room-compiler:2.7.2")
    add("kspIosSimulatorArm64", "androidx.room:room-compiler:2.7.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
    androidTestImplementation("androidx.room:room-testing:2.7.2")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    "sandboxImplementation"("androidx.compose.ui:ui-test-manifest")
    "devicecheckImplementation"("androidx.compose.ui:ui-test-manifest")
    "restorecheckImplementation"("androidx.compose.ui:ui-test-manifest")
}
