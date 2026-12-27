import java.net.URI
import java.security.MessageDigest

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ktlint)
}

android {
    namespace = "io.github.koyatofu.astr"
    compileSdk {
        // Compose BOM 2026.12.00 のライブラリが 37.1 以上を要求するため、マイナー API レベルまで指定する
        version =
            release(37) {
                minorApiLevel = 2
            }
    }

    defaultConfig {
        applicationId = "io.github.koyatofu.astr.g2"
        minSdk = 29
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
        ndk {
            // 名前を聞く耳は、機種ごとの部品が大きい。スマホとエミュレーターの分だけを入れる
            abiFilters += setOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    androidResources {
        // もう縮めてあるので、二重に縮めない
        noCompress += "zip"
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    lint {
        warningsAsErrors = true
        abortOnError = true
        // 新しいバージョンが出ただけで CI が落ちないように、バージョン更新の通知は除外する
        disable +=
            setOf(
                "GradleDependency",
                "NewerVersionAvailable",
                "AndroidGradlePluginVersion",
                "OldTargetApi"
            )
    }
}

kotlin {
    compilerOptions {
        allWarningsAsErrors.set(true)
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

ktlint {
    version.set(libs.versions.ktlint)
}

/** 名前を聞く耳の、日本語のモデルを取ってくる。大きいのでリポジトリには入れず、中身を確かめて使う。 */
@CacheableTask
abstract class FetchEarModel : DefaultTask() {
    @get:Input
    abstract val url: Property<String>

    @get:Input
    abstract val sha256: Property<String>

    @get:OutputDirectory
    abstract val assets: DirectoryProperty

    @TaskAction
    fun fetch() {
        val bytes = URI(url.get()).toURL().openStream().use { it.readBytes() }
        val found = MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }
        check(found == sha256.get()) { "モデルの中身が、確かめたものと違う: $found" }
        assets.get().file("ear-ja.zip").asFile.writeBytes(bytes)
    }
}

val fetchEarModel = tasks.register<FetchEarModel>("fetchEarModel") {
    url.set("https://alphacephei.com/vosk/models/vosk-model-small-ja-0.22.zip")
    sha256.set("efa092d280153a77615e9e0c7d7283e93e600de3d19d3bec686c57ef19d52eac")
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(fetchEarModel, FetchEarModel::assets)
    }
}

dependencies {
    implementation(project(":mind"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.navigation.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.okhttp)
    // 名前を、端末の中だけで聞き分ける
    implementation(libs.vosk.android)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
