import java.util.Properties
import java.util.zip.ZipFile
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.google.devtools.ksp")
}

android {
    namespace = "com.readnovel.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.readnovel.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 8
        versionName = "1.2.4"
    }

    signingConfigs {
        create("release") {
            val propsFile = rootProject.file("keystore.properties")
            if (propsFile.exists()) {
                val props = Properties().apply { propsFile.inputStream().use { load(it) } }
                storeFile = rootProject.file(props.getProperty("storeFile"))
                storePassword = props.getProperty("storePassword")
                keyAlias = props.getProperty("keyAlias")
                keyPassword = props.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            val releaseSigning = signingConfigs.getByName("release")
            if (releaseSigning.storeFile != null) {
                signingConfig = releaseSigning
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/DEPENDENCIES",
                "/META-INF/INDEX.LIST",
                "/META-INF/LICENSE.md",
                "/META-INF/NOTICE.md",
            )
        }
    }
    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all { test ->
            // Optional local offline Robolectric runtime (useful on networks where Maven Central is slow).
            val depsDir = rootProject.file("robolectric-deps")
            if (depsDir.isDirectory) {
                test.systemProperty("robolectric.offline", "true")
                test.systemProperty("robolectric.dependency.dir", depsDir.absolutePath)
            }
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.09.01"))
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("androidx.navigation:navigation-compose:2.9.5")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")

    implementation("androidx.room:room-runtime:2.8.3")
    implementation("androidx.room:room-ktx:2.8.3")
    ksp("androidx.room:room-compiler:2.8.3")

    implementation("androidx.datastore:datastore-preferences:1.2.0")
    implementation("androidx.documentfile:documentfile:1.1.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    implementation("org.jsoup:jsoup:1.21.2")

    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation(platform("androidx.compose:compose-bom:2025.09.01"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("androidx.test:core:1.7.0")
    testImplementation("androidx.test.ext:junit:1.3.0")
}

/**
 * Pure-build gate. Fails the build if the shipped release would gain any permission, network capability,
 * unexpected exported component, forbidden SDK or native library. Run before every release:
 *   ./gradlew :app:verifyPureRelease
 */
tasks.register("verifyPureRelease") {
    group = "verification"
    description = "Verifies that the release APK stays pure: zero permissions, no network/SDKs, size budget."
    dependsOn("assembleRelease")
    doLast {
        val errors = mutableListOf<String>()
        val manifestFile = layout.buildDirectory
            .file("intermediates/merged_manifests/release/processReleaseManifest/AndroidManifest.xml").get().asFile
        if (!manifestFile.isFile) {
            throw GradleException("Merged manifest not found: ${manifestFile.absolutePath}")
        }
        val text = manifestFile.readText()
        Regex("""<(uses-permission|uses-permission-sdk-23|permission)\b[^>]*android:name="([^"]+)"""")
            .findAll(text)
            .forEach { errors += "unexpected <${it.groupValues[1]}> ${it.groupValues[2]}" }
        if (text.contains("<queries")) errors += "unexpected <queries> block"
        if (!text.contains("android:allowBackup=\"false\"")) errors += "android:allowBackup must be false"
        if (text.contains("android:debuggable=\"true\"")) errors += "release must not be debuggable"
        if (!text.contains("android:usesCleartextTraffic=\"false\"")) errors += "usesCleartextTraffic must be false"
        if (!text.contains("android:dataExtractionRules=")) errors += "dataExtractionRules missing"
        val exportedCount = Regex("""android:exported="true"""").findAll(text).count()
        // MainActivity + AndroidX ProfileInstallReceiver (guarded by android.permission.DUMP, system-only).
        val hasProfileReceiver = text.contains("androidx.profileinstaller.ProfileInstallReceiver") &&
            text.contains("android:permission=\"android.permission.DUMP\"")
        if (exportedCount != 2 || !hasProfileReceiver) {
            errors += "unexpected exported components: found $exportedCount; expected MainActivity + DUMP-protected ProfileInstallReceiver"
        }

        // Signed locally -> app-release.apk; unsigned CI build -> app-release-unsigned.apk.
        val signedApk = layout.buildDirectory.file("outputs/apk/release/app-release.apk").get().asFile
        val apk = if (signedApk.isFile) signedApk else layout.buildDirectory.file("outputs/apk/release/app-release-unsigned.apk").get().asFile
        if (!apk.isFile) {
            errors += "Release APK not found: ${apk.absolutePath}"
        } else {
            val maxBytes = 12L * 1024 * 1024
            if (apk.length() > maxBytes) errors += "APK exceeds 12 MiB budget: ${apk.length()} bytes"
            ZipFile(apk).use { zip ->
                val allowedNative = setOf("libandroidx.graphics.path.so", "libdatastore_shared_counter.so")
                zip.entries().asSequence()
                    .filter { it.name.startsWith("lib/") && it.name.endsWith(".so") }
                    .forEach { entry ->
                        val base = entry.name.substringAfterLast('/')
                        if (base !in allowedNative) errors += "unexpected native library: ${entry.name}"
                    }
            }
        }

        val forbiddenTokens = listOf(
            "firebase", "play-services", "com.google.android.gms", "ads-identifier", "umeng", "bugly",
            "appsflyer", "okhttp", "retrofit", "ktor-client", "exoplayer", "media3", "feature:sync",
        )
        configurations.getByName("releaseRuntimeClasspath").resolvedConfiguration.resolvedArtifacts.forEach { artifact ->
            val id = artifact.moduleVersion.id.toString().lowercase()
            forbiddenTokens.forEach { token ->
                if (id.contains(token)) errors += "forbidden dependency: $id (matched '$token')"
            }
        }
        if (errors.isNotEmpty()) {
            throw GradleException("verifyPureRelease FAILED:/n - " + errors.joinToString("\n - "))
        }
        println(
            "verifyPureRelease OK: zero permissions, zero <queries>, allowBackup=false, " +
                "exportedComponents=$exportedCount, APK=${apk.length()} bytes, no forbidden SDKs/native libs",
        )
    }
}
