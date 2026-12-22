plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Optional local-only input. 车机版同样需要 CarPlay 认证资产，否则 DiPlayBootstrap.ensure 会抛错。
val localAuthenticationAssets = providers.environmentVariable("DIPLAY_AUTH_ASSETS_DIR")
    .orNull?.let { file(it).canonicalFile }

android {
    namespace = "com.shilapi.xcertplay"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.kiaplay"
        minSdk = 28
        targetSdk = 37
        versionCode = 1202
        versionName = "1.2.2"

    }

    signingConfigs {
        create("release") {
            storeFile = file(
                providers.environmentVariable("ANDROID_KEYSTORE_PATH")
                    .getOrElse("missing-release-keystore.jks"),
            )
            storePassword = providers.environmentVariable("ANDROID_KEYSTORE_PASSWORD").getOrElse("")
            keyAlias = providers.environmentVariable("ANDROID_KEY_ALIAS").getOrElse("")
            keyPassword = providers.environmentVariable("ANDROID_KEY_PASSWORD").getOrElse("")
        }
    }

    buildTypes {
        release {
            optimization {
                enable = false
            }
            signingConfig = signingConfigs.getByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
    }

    localAuthenticationAssets?.let { sourceSets.getByName("main").assets.srcDir(it) }
}

/** 缺认证资产时明确报错，而不是出一个「能装但连不上 CarPlay」的包。 */
val verifyCarAuthentication by tasks.registering {
    group = "verification"
    description = "Require DIPLAY_AUTH_ASSETS_DIR with both runtime authentication files."
    val directory = localAuthenticationAssets
    doLast {
        check(directory != null) { "车机版需要 DIPLAY_AUTH_ASSETS_DIR（含 offline-mfi/identity.pk8 与 certificate.p7b）" }
        check(listOf("identity.pk8", "certificate.p7b").all {
            directory.resolve("offline-mfi/$it").let { f -> f.isFile && f.length() > 0 }
        }) { "CarPlay 认证文件缺失或为空" }
    }
}
tasks.register("assembleStandaloneDebug") {
    group = "build"
    description = "Build a car APK with explicitly provisioned authentication."
    dependsOn(verifyCarAuthentication, "assembleDebug")
}

dependencies {
    implementation(project(":common"))
    implementation(project(":shared"))
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.app.automotive)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
