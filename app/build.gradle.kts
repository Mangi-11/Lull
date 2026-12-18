import com.android.build.api.variant.ApplicationVariant

plugins {
    alias(libs.plugins.android.application)
}

val releaseVersionName = "0.1.0"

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
        versionCode = 1
        versionName = releaseVersionName
        ndk {
            abiFilters += "arm64-v8a"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            vcsInfo.include = false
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
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

androidComponents {
    onVariants(selector().withBuildType("release")) { variant: ApplicationVariant ->
        variant.outputs.forEach { output ->
            output.outputFileName.set("Lull-$releaseVersionName.apk")
        }
    }
    onVariants(selector().withBuildType("debug")) { variant: ApplicationVariant ->
        variant.outputs.forEach { output ->
            output.outputFileName.set("Lull-$releaseVersionName-debug.apk")
        }
    }
}

dependencies {
    compileOnly(libs.libxposed.api)
    implementation(libs.dexkit)
}
