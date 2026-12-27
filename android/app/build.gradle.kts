import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

val productVersion = rootProject.file("../VERSION").readText().trim()

// Keep APK upgrades ordered by version, even when backports are built later.
fun androidVersionCode(version: String): Int {
    val match = Regex("""(0|[1-9]\d*)\.(0|[1-9]\d{0,2})\.(0|[1-9]\d{0,2})(?:-(alpha|beta|rc)\.([1-9]|1[0-5]))?""")
        .matchEntire(version) ?: error("Unsupported Android version: $version")
    val (major, minor, patch, stage, number) = match.destructured
    val core = major.toInt() * 1_000_000L + minor.toInt() * 1_000L + patch.toInt()
    val build = when (stage) {
        "alpha" -> number.toInt()
        "beta" -> 15 + number.toInt()
        "rc" -> 30 + number.toInt()
        else -> 49
    }
    val code = core * 50 + build
    require(code <= 2_100_000_000) { "Android versionCode exceeds the Play limit: $code" }
    return code.toInt()
}

// Keep stock POI images available to the design mockups without bundling them in the app.
val tripCovers = layout.buildDirectory.dir("generated/tripCovers")
val syncTripCovers = tasks.register<Sync>("syncTripCovers") {
    from(rootProject.file("../assets/photos"))
    include(listOf("beach", "hills", "trail", "porto", "kyoto", "dolomites").map {
        "drawable-nodpi/travel_$it.webp"
    })
    into(tripCovers)
}
tasks.named("preBuild") { dependsOn(syncTripCovers) }

android {
    namespace = "app.illuc.android"
    compileSdk = 37
    buildToolsVersion = "36.0.0"

    // Use the same offline artwork, cartography and type as the web client.
    sourceSets.getByName("main").assets.directories.add(rootProject.file("../assets/ui").absolutePath)
    sourceSets.getByName("main").assets.directories.add(rootProject.file("../web/src/assets/maps").absolutePath)

    sourceSets.getByName("main").res.directories.add(tripCovers.get().asFile.absolutePath)

    defaultConfig {
        applicationId = providers.gradleProperty("illuc.applicationId").orElse("app.illuc.android").get()
        minSdk = 26
        targetSdk = 37
        versionCode = androidVersionCode(productVersion)
        versionName = productVersion

        val offlineStyle = providers.gradleProperty("illuc.offlineStyleUrl").orElse("").get()
        require(offlineStyle.matches(Regex("[A-Za-z0-9._:/%~-]*"))) { "Invalid offline style URL" }
        buildConfigField("String", "OFFLINE_STYLE_URL", "\"$offlineStyle\"")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
        }
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = false
        warningsAsErrors = false
        disable += setOf("GradleDependency", "AndroidGradlePluginVersion", "NewerVersionAvailable")
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_21)
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
    arg("room.incremental", "true")
    arg("room.generateKotlin", "true")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.backdrop)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.maplibre)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit4)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.room.testing)
}
