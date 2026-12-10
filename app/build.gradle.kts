plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

// 签名：优先读项目根目录 signing.properties，其次读环境变量（CI 注入）；两者都没有时不创建 release 配置，
// buildTypes 里会回退到 debug 签名。PR 构建拿不到 secrets，自然就是 debug 签名，不会泄露密钥。
val signingPropsFile = rootProject.file("signing.properties")

android {
    namespace = "io.github.onimaimai.hyperautotask"
    compileSdk = 36
    defaultConfig {
        applicationId = "io.github.onimaimai.hyperautotask"
        minSdk = 29
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"
    }

    buildFeatures {
        buildConfig = true
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }

    packaging {
        resources {
            excludes += setOf("META-INF/LICENSE*", "META-INF/*.version", "kotlin-tooling-metadata.json")
        }
    }

    signingConfigs {
        if (signingPropsFile.exists()) {
            create("release") {
                val p = java.util.Properties().apply { signingPropsFile.inputStream().use { load(it) } }
                storeFile = p.getProperty("storeFile")?.let { rootProject.file(it) }
                storePassword = p.getProperty("storePassword")
                keyAlias = p.getProperty("keyAlias")
                keyPassword = p.getProperty("keyPassword")
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
                enableV4Signing = true
            }
        } else if (System.getenv("SIGNING_STORE_FILE") != null) {
            create("release") {
                storeFile = file(System.getenv("SIGNING_STORE_FILE"))
                storePassword = System.getenv("SIGNING_STORE_PASSWORD")
                keyAlias = System.getenv("SIGNING_KEY_ALIAS")
                keyPassword = System.getenv("SIGNING_KEY_PASSWORD")
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
                enableV4Signing = true
            }
        }
    }
}

dependencies {
    compileOnly(libs.xposed.api)
    implementation(libs.bundles.ui)
    implementation(libs.gson)
}
