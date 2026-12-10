import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
}

// 签名：优先读项目根目录 signing.properties，其次读环境变量（CI 注入）；两者都没有时不创建 release 配置，
// buildTypes 里会回退到 debug 签名。PR 构建拿不到 secrets，自然就是 debug 签名，不会泄露密钥。
//
// 注意：必须用顶部 import 引入 Properties。应用 Android 插件后，脚本里的 `java` 会被解析为
// JavaPluginExtension（AGP 的 DSL 扩展），写成 java.util.Properties 会报 Unresolved reference 'util'。
val signingPropsFile = rootProject.file("signing.properties")
val signingProps: Map<String, String> = if (signingPropsFile.exists()) {
    val props = Properties().apply { signingPropsFile.inputStream().use { load(it) } }
    props.stringPropertyNames().associateWith { props.getProperty(it) }
} else {
    emptyMap()
}
val envSigning: Map<String, String> = listOf(
    "SIGNING_STORE_FILE" to "storeFile",
    "SIGNING_STORE_PASSWORD" to "storePassword",
    "SIGNING_KEY_ALIAS" to "keyAlias",
    "SIGNING_KEY_PASSWORD" to "keyPassword",
).associate { (env, _) -> env to (System.getenv(env) ?: "") }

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

    packaging {
        resources {
            excludes += setOf("META-INF/LICENSE*", "META-INF/*.version", "kotlin-tooling-metadata.json")
        }
        // Xposed 模块声明文件（module.prop / scope.list）位于 META-INF/xposed/，必须保留
        merges += setOf("META-INF/xposed/*")
    }

    signingConfigs {
        if (signingProps.isNotEmpty()) {
            create("release") {
                storeFile = signingProps["storeFile"]?.takeIf { it.isNotBlank() }?.let { rootProject.file(it) }
                storePassword = signingProps["storePassword"]
                keyAlias = signingProps["keyAlias"]
                keyPassword = signingProps["keyPassword"]
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
                enableV4Signing = true
            }
        } else {
            val envFile = envSigning["SIGNING_STORE_FILE"]?.takeIf { it.isNotBlank() }
            if (envFile != null) {
                create("release") {
                    storeFile = file(envFile)
                    storePassword = envSigning["SIGNING_STORE_PASSWORD"]
                    keyAlias = envSigning["SIGNING_KEY_ALIAS"]
                    keyPassword = envSigning["SIGNING_KEY_PASSWORD"]
                    enableV1Signing = true
                    enableV2Signing = true
                    enableV3Signing = true
                    enableV4Signing = true
                }
            }
        }
    }
}

dependencies {
    compileOnly(libs.xposed.api)
    implementation(libs.bundles.ui)
    implementation(libs.gson)
}
