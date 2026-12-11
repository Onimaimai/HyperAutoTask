import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    // AGP 9 不再接受 kotlin-android 插件，但 Compose 仍需显式应用编译插件
    alias(libs.plugins.kotlin.compose)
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
    // Compose 1.12 / Miuix 0.9.4 的 AAR 元数据要求 compileSdk >= 37
    compileSdk = 37
    defaultConfig {
        applicationId = "io.github.onimaimai.hyperautotask"
        minSdk = 29
        targetSdk = 36
        versionCode = 10
        versionName = "1.7.0"
    }

    buildFeatures {
        buildConfig = true
        compose = true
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
        // Xposed 模块声明文件（module.prop / scope.list / java_init.list）位于 META-INF/xposed/，必须保留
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

// 把 src/stub 下的宿主类桩（TaskItem 等）编成 jar，仅供 compileOnly。
// 桩不打包进 APK；运行时由 ScriptItemHook 用宿主 ClassLoader 重新定义脚本项，使父类绑定宿主真实 TaskItem。
val compileHostStub by tasks.registering(JavaCompile::class) {
    source(fileTree("src/stub/java"))
    // AGP 9 不再在 ApplicationExtension 上暴露 bootClasspath，sdkComponents 才是稳定入口
    classpath = files(androidComponents.sdkComponents.bootClasspath)
    destinationDirectory.set(layout.buildDirectory.dir("intermediates/hostStub/classes"))
    sourceCompatibility = "17"
    targetCompatibility = "17"
}

val hostStubJar by tasks.registering(Jar::class) {
    archiveFileName.set("host-stub.jar")
    destinationDirectory.set(layout.buildDirectory.dir("generated/hostStub"))
    from(compileHostStub)
}

dependencies {
    compileOnly(libs.xposed.api)

    // 宿主类的编译期桩：只参与编译，不打进 APK（见上方 hostStubJar 任务）。
    // Provider<File> 形式：编译任务会隐式依赖 hostStubJar，且不在配置阶段 realize 任务
    compileOnly(files(hostStubJar.map { it.archiveFile.get().asFile }))

    implementation(libs.miuix.ui)
    implementation(libs.miuix.preference)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.material.icons.extended)
    implementation(libs.gson)
}
