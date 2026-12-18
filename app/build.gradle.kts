import com.android.build.api.variant.ApplicationVariant
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val releaseVersionName = "0.1.1"
val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.isFile) {
        file.inputStream().use(::load)
    }
}

fun signingProp(propName: String, envName: String): String? =
    System.getenv(envName)?.takeIf { it.isNotBlank() }
        ?: localProperties.getProperty(propName)?.takeIf { it.isNotBlank() }

val releaseStoreFile = signingProp("lull.storeFile", "LULL_STORE_FILE")?.let(::file)
val releaseStorePassword = signingProp("lull.storePassword", "LULL_STORE_PASSWORD")
val releaseKeyAlias = signingProp("lull.keyAlias", "LULL_KEY_ALIAS")
val releaseKeyPassword = signingProp("lull.keyPassword", "LULL_KEY_PASSWORD")
val hasReleaseSigning = releaseStoreFile?.isFile == true &&
    releaseStorePassword != null &&
    releaseKeyAlias != null &&
    releaseKeyPassword != null

android {
    namespace = "io.github.mangi.lull"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "io.github.mangi.lull"
        minSdk = 27
        targetSdk = 37
        versionCode = 2
        versionName = releaseVersionName
        ndk {
            abiFilters += "arm64-v8a"
        }
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = releaseStoreFile
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            vcsInfo.include = false
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
    packaging {
        dex {
            useLegacyPackaging = true
        }
        // LSPosed 通过 base.apk!/lib/<abi> 直接 mmap 加载模块 so，必须保持未压缩。
        jniLibs {
            useLegacyPackaging = false
        }
        resources {
            merges += "META-INF/xposed/*"
            excludes += "**"
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

androidComponents {
    onVariants(selector().withBuildType("release")) { variant: ApplicationVariant ->
        variant.outputs.forEach { output ->
            output.outputFileName.set("Lull-v$releaseVersionName.apk")
        }
    }
    onVariants(selector().withBuildType("debug")) { variant: ApplicationVariant ->
        variant.outputs.forEach { output ->
            output.outputFileName.set("Lull-v$releaseVersionName-debug.apk")
        }
    }
}

dependencies {
    compileOnly(libs.libxposed.api)
    implementation(libs.libxposed.service)
    implementation(libs.dexkit)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
}
