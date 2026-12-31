import java.util.concurrent.TimeUnit

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.hilt.android)
    alias(libs.plugins.ksp)
    alias(libs.plugins.chaquopy)
}

android {
    namespace = "com.instaflow.hasyim56"
    compileSdk = 36
    ndkVersion = "27.2.12479018"

    defaultConfig {
        applicationId = "com.instaflow.hasyim56"
        minSdk = 26
        targetSdk = 35
        val ciVersionCode = providers.gradleProperty("versionCode").orNull?.toIntOrNull()?.takeIf { it > 0 }
        versionCode = ciVersionCode ?: 2
        versionName = "1.2.1.h56"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables.useSupportLibrary = true

        // Dynamically detect repository metadata without hardcoding owner/repo/URL
        val repoRootDir = rootDir.parentFile ?: rootDir
        val githubSlugRegex = Regex(
            pattern = "^(?:https?://github\\.com/|git@github\\.com:|ssh://git@github\\.com/)([A-Za-z0-9_.-]+)/([A-Za-z0-9_.-]+?)(?:\\.git)?/?$",
            option = RegexOption.IGNORE_CASE
        )
        val bareSlugRegex = Regex("^([A-Za-z0-9_.-]+)/([A-Za-z0-9_.-]+?)(?:\\.git)?$")
        val releaseUrlRegex = Regex(
            pattern = "https://github\\.com/([A-Za-z0-9_.-]+)/([A-Za-z0-9_.-]+)/releases",
            option = RegexOption.IGNORE_CASE
        )

        fun parseSlug(raw: String?): Pair<String, String>? {
            val cleaned = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            githubSlugRegex.matchEntire(cleaned)?.let { m ->
                return m.groupValues[1] to m.groupValues[2]
            }
            bareSlugRegex.matchEntire(cleaned)?.let { m ->
                return m.groupValues[1] to m.groupValues[2]
            }
            return null
        }

        fun escapeBuildConfig(raw: String): String =
            raw.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "")

        val propRepo = providers.gradleProperty("githubRepo").orNull
        val envRepo = System.getenv("GITHUB_REPOSITORY")
        val gitRemoteRepo = runCatching {
            val proc = ProcessBuilder("git", "-C", repoRootDir.absolutePath, "remote", "get-url", "origin")
                .redirectErrorStream(true)
                .start()
            val finished = proc.waitFor(5, TimeUnit.SECONDS)
            if (finished && proc.exitValue() == 0) {
                proc.inputStream.bufferedReader().readText().trim()
            } else {
                null
            }
        }.getOrNull()

        val pkgJsonRepo = runCatching {
            val pkgFile = File(repoRootDir, "package.json")
            if (pkgFile.isFile) {
                val content = pkgFile.readText()
                Regex("\"repository\"\\s*:\\s*(?:\\{[^}]*\"url\"\\s*:\\s*)?\"([^\"]+)\"")
                    .find(content)?.groupValues?.getOrNull(1)
            } else {
                null
            }
        }.getOrNull()

        val readmeReleaseRepo = runCatching {
            val candidates = mutableListOf<String>()
            val readmeFile = File(repoRootDir, "README.md")
            if (readmeFile.isFile) {
                releaseUrlRegex.findAll(readmeFile.readText()).forEach { m ->
                    candidates.add("${m.groupValues[1]}/${m.groupValues[2]}")
                }
            }
            val workflowsDir = File(repoRootDir, ".github/workflows")
            if (workflowsDir.isDirectory) {
                workflowsDir.listFiles { f -> f.isFile && (f.name.endsWith(".yml") || f.name.endsWith(".yaml")) }
                    ?.forEach { wf ->
                        releaseUrlRegex.findAll(wf.readText()).forEach { m ->
                            candidates.add("${m.groupValues[1]}/${m.groupValues[2]}")
                        }
                    }
            }
            candidates.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
        }.getOrNull()

        val detectedRepo = parseSlug(propRepo)
            ?: parseSlug(envRepo)
            ?: parseSlug(gitRemoteRepo)
            ?: parseSlug(pkgJsonRepo)
            ?: parseSlug(readmeReleaseRepo)

        val repoOwner = detectedRepo?.first.orEmpty()
        val repoName = detectedRepo?.second.orEmpty()
        val repoUrl = if (repoOwner.isNotEmpty() && repoName.isNotEmpty()) {
            "https://github.com/$repoOwner/$repoName"
        } else {
            ""
        }
        val relBuildConfigPath = runCatching {
            buildFile.relativeTo(repoRootDir).invariantSeparatorsPath
        }.getOrElse { "android-app/app/build.gradle.kts" }
        val workflowsDirFile = File(repoRootDir, ".github/workflows")
        val relWorkflowDir = if (workflowsDirFile.isDirectory) {
            runCatching { workflowsDirFile.relativeTo(repoRootDir).invariantSeparatorsPath }
                .getOrElse { ".github/workflows" }
        } else {
            ""
        }
        val allowPrerelease = (
            providers.gradleProperty("allowPrereleaseUpdates").orNull
                ?: System.getenv("ALLOW_PRERELEASE_UPDATES")
                ?: "true"
        ).trim().equals("true", ignoreCase = true)

        buildConfigField("String", "GITHUB_REPO_OWNER", "\"${escapeBuildConfig(repoOwner)}\"")
        buildConfigField("String", "GITHUB_REPO_NAME", "\"${escapeBuildConfig(repoName)}\"")
        buildConfigField("String", "GITHUB_REPO_URL", "\"${escapeBuildConfig(repoUrl)}\"")
        buildConfigField("String", "BUILD_CONFIG_PATH", "\"${escapeBuildConfig(relBuildConfigPath)}\"")
        buildConfigField("String", "WORKFLOW_DIR", "\"${escapeBuildConfig(relWorkflowDir)}\"")
        buildConfigField("boolean", "ALLOW_PRERELEASE_UPDATES", allowPrerelease.toString())

        val allowedAbis = listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        val requestedAbis = (
            providers.gradleProperty("targetAbis").orNull
                ?: System.getenv("TARGET_ABIS")
                ?: ""
        )
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        val resolvedAbis = if (requestedAbis.isEmpty()) {
            allowedAbis
        } else {
            val invalidAbis = requestedAbis.filterNot { it in allowedAbis }
            require(invalidAbis.isEmpty()) {
                "Unsupported ABI(s) in -PtargetAbis: $invalidAbis. Allowed: $allowedAbis"
            }
            requestedAbis
        }

        // Chaquopy 17 requires ndk.abiFilters instead of Gradle splits.abi.
        // Default keeps all 3 ABIs; pass -PtargetAbis=arm64-v8a for single-ABI release APKs.
        ndk {
            abiFilters += resolvedAbis
        }

        externalNativeBuild {
            cmake {
                cppFlags += listOf("-std=c++17", "-fexceptions", "-frtti")
                val requireTinyAsr = (
                    providers.gradleProperty("requireTinyAsr").orNull
                        ?: System.getenv("REQUIRE_TINYASR")
                        ?: "false"
                ).trim().let { it.equals("true", ignoreCase = true) || it == "1" }
                arguments += buildList {
                    add("-DANDROID_STL=c++_shared")
                    add("-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON")
                    if (requireTinyAsr) {
                        add("-DREQUIRE_TINYASR=ON")
                    }
                }
            }
        }
    }

    val releaseStorePath = providers.gradleProperty("releaseKeystorePath").orNull
        ?: System.getenv("RELEASE_KEYSTORE_PATH")
    val releaseStorePassword = providers.gradleProperty("releaseKeystorePassword").orNull
        ?: System.getenv("RELEASE_KEYSTORE_PASSWORD")
    val releaseKeyAlias = providers.gradleProperty("releaseKeyAlias").orNull
        ?: System.getenv("RELEASE_KEY_ALIAS")
    val releaseKeyPassword = providers.gradleProperty("releaseKeyPassword").orNull
        ?: System.getenv("RELEASE_KEY_PASSWORD")
    val releaseKeystoreFile = releaseStorePath
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?.let { file(it) }
    val hasReleaseSigning = releaseKeystoreFile?.isFile == true &&
        !releaseStorePassword.isNullOrBlank() &&
        !releaseKeyAlias.isNullOrBlank() &&
        !releaseKeyPassword.isNullOrBlank()

    signingConfigs {
        getByName("debug") {
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
        }
        if (hasReleaseSigning) {
            create("release") {
                storeFile = releaseKeystoreFile
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("debug")
            isMinifyEnabled = false
            buildConfigField("String", "API_BASE_URL", "\"http://10.0.2.2:8080/\"")
        }
        release {
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            ndk {
                // Keeps release APKs stripped; embeds symbol tables only in AAB BUNDLE-METADATA
                // (stripped by Google Play before user download) for native crash symbolication.
                debugSymbolLevel = "SYMBOL_TABLE"
            }
            buildConfigField("String", "API_BASE_URL", "\"https://api.instaflow.example.com/\"")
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
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }
    bundle {
        abi {
            enableSplit = true
        }
        density {
            enableSplit = true
        }
        language {
            enableSplit = true
        }
    }
    packaging {
        jniLibs {
            // Required uncompressed & 16 KB page-aligned packaging for Android 15+/16 compliance
            // and direct mmap (avoids extracting duplicate .so bytes onto user storage on install).
            useLegacyPackaging = false
            pickFirsts += listOf("lib/*/libc++_shared.so")
        }
        resources {
            excludes += listOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/DEPENDENCIES",
                "/META-INF/LICENSE",
                "/META-INF/LICENSE.txt",
                "/META-INF/NOTICE",
                "/META-INF/NOTICE.txt",
                "/META-INF/INDEX.LIST",
                "/META-INF/maven/**",
                "/META-INF/proguard/**",
                "/META-INF/com.android.tools/**",
                "DebugProbesKt.bin"
            )
        }
    }
    lint {
        abortOnError = true
        warningsAsErrors = false
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion")
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
    }
}

chaquopy {
    defaultConfig {
        version = "3.11"
        pip {
            // Reproducible stable pins verified against Python 3.11 and Chaquopy wheel index.
            // Never enable runtime pip self-update inside the Android production app.
            install("yt-dlp==2026.12.12")
            install("certifi==2026.11.20")
            install("requests==2.34.2")
            install("urllib3==2.8.1")
            install("mutagen==1.48.1")
            install("websockets==17.4")
            // Pinned to latest cp311 Android wheels on chaquo.com/pypi-13.1/ (PyPI latest lacks prebuilt Android cp311 wheels).
            install("pycryptodomex==3.21.0")
            install("brotli==1.0.7")
            install("instaloader==4.16.1")
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.hilt.navigation.compose)
    implementation(libs.hilt.work)
    ksp(libs.hilt.work.compiler)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    implementation(libs.datastore.preferences)
    implementation(libs.work.runtime.ktx)
    implementation(libs.biometric)

    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)
    implementation(libs.retrofit)
    implementation(libs.retrofit.kotlinx.serialization)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.coil.compose)
    implementation(project(":capacitor-android"))
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.documentfile)
    implementation(libs.mlkit.translate)
    implementation(libs.ffmpeg.kit)

    testImplementation(libs.junit)
    testImplementation(libs.mockk)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation("org.json:json:20261213")

    androidTestImplementation(libs.androidx.test.ext)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.work.testing)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

// Non-destructive staging task that copies the built release APK to release-assets/<name>
// using consistent ABI naming while preserving Gradle's original outputs and output-metadata.json.
tasks.register("stageReleaseApk") {
    group = "build"
    description = "Copies the release APK into android-app/release-assets/ with consistent ABI naming."
    dependsOn("assembleRelease")
    doLast {
        val rawAbis = (
            providers.gradleProperty("targetAbis").orNull
                ?: System.getenv("TARGET_ABIS")
                ?: ""
        )
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        val resolvedName = providers.gradleProperty("apkOutputName").orNull
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: when (rawAbis) {
                listOf("arm64-v8a") -> "instaflow_arm64_release.apk"
                listOf("armeabi-v7a") -> "instaflow_arm32_release.apk"
                listOf("x86_64") -> "instaflow_x86_64_release.apk"
                else -> "instaflow_universal_release.apk"
            }
        val apkDir = layout.buildDirectory.dir("outputs/apk/release").get().asFile
        val preferredApk = File(apkDir, "app-release.apk")
        val sourceApk = if (preferredApk.isFile) {
            preferredApk
        } else {
            apkDir.walkTopDown()
                .maxDepth(2)
                .firstOrNull { f ->
                    f.isFile &&
                        f.extension.equals("apk", ignoreCase = true) &&
                        !f.name.contains("unsigned", ignoreCase = true) &&
                        !f.name.contains("androidTest", ignoreCase = true)
                }
        } ?: error("No signed release APK found in ${apkDir.absolutePath}")

        val stagingDir = File(rootDir, "release-assets")
        stagingDir.mkdirs()
        val targetApk = File(stagingDir, resolvedName)
        sourceApk.copyTo(targetApk, overwrite = true)
        logger.lifecycle("Staged release APK (${targetApk.length()} bytes): ${targetApk.absolutePath}")
    }
}

