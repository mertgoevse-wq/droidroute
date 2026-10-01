import org.gradle.api.artifacts.Configuration
import java.util.Properties
import java.util.zip.ZipFile

plugins {
    id("com.android.application") version "8.7.2"
    id("org.jetbrains.kotlin.android") version "2.0.20"
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.20"
    id("org.jetbrains.kotlin.plugin.serialization") version "2.0.20"
    id("org.jetbrains.kotlin.kapt") version "2.0.20"
}

// Robolectric on ARM64 Linux: the Conscrypt shaded into Robolectric's android-all jar
// ships no linux-aarch_64 native. Extract the .so from the Conscrypt uber jar onto the
// unit-test JVM library path so DAO tests can run on the build device (aarch64).
//
// 2.6.0 is the first release whose uber jar carries linux-aarch_64; 2.5.2 has only
// x86_64/osx/windows, so pinning it makes every Robolectric DAO test die with
// UnsatisfiedLinkError on an aarch64 host. Verified against the jars themselves:
//   2.5.2 -> META-INF/native/libconscrypt_openjdk_jni-linux-x86_64.so
//   2.6.0 -> META-INF/native/libconscrypt_openjdk_jni-linux-aarch_64.so
val conscryptVersion = "2.6.0"
val conscryptUber: Configuration = configurations.create("conscryptUber")
conscryptUber.isTransitive = false
dependencies.add("conscryptUber", "org.conscrypt:conscrypt-openjdk-uber:$conscryptVersion")

val conscryptJniDir = layout.buildDirectory.dir("conscrypt-jni")
val extractConscryptNative by tasks.registering {
    doLast {
        val outDir = conscryptJniDir.get().asFile
        outDir.mkdirs()
        val jar = conscryptUber.singleFile
        ZipFile(jar).use { zip ->
            // Matched on the file name, not on a directory prefix: the uber jar
            // puts them under META-INF/native/, while Robolectric's shaded copy
            // uses native-conscrypt-openjdk/. A prefix here silently matched
            // nothing and degraded into a warning on every build.
            val entries = zip.entries().asSequence()
                .filter { entry ->
                    !entry.isDirectory && entry.name.endsWith("linux-aarch_64.so")
                }
                .toList()
            if (entries.isEmpty()) {
                // A Conscrypt release without an aarch_64 Linux native. Do not fail
                // the build — the limitation is recorded in status/ERRORS.md — but
                // say which version is pinned, because that is the actionable part.
                println(
                    "WARNING: ${jar.name} has no linux-aarch_64 native; Robolectric DAO " +
                        "tests will not run on this host. See status/ERRORS.md."
                )
                return@doLast
            }
            for (entry in entries) {
                val target = outDir.resolve(entry.name.substringAfterLast('/'))
                zip.getInputStream(entry).use { input -> target.outputStream().use { output -> input.copyTo(output) } }
            }
        }
    }
}

android {
    namespace = "com.droidroute.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.droidroute.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables.useSupportLibrary = true
    }

    signingConfigs {
        create("release") {
            // Local builds: keystore.properties in the repo root (git-ignored).
            // CI: the workflow injects env vars instead (see docs/signing.md).
            val keystorePropertiesFile = rootProject.file("keystore.properties")
            val keystoreProperties = Properties().apply {
                if (keystorePropertiesFile.exists()) {
                    keystorePropertiesFile.inputStream().use { load(it) }
                }
            }
            val env = System.getenv()
            val storeFileValue = keystoreProperties.getProperty("storeFile")
                ?: env["SIGNING_STORE_FILE"]
            if (storeFileValue != null) {
                storeFile = file(storeFileValue)
                storePassword = keystoreProperties.getProperty("storePassword")
                    ?: env["SIGNING_STORE_PASSWORD"]
                keyAlias = keystoreProperties.getProperty("keyAlias") ?: env["SIGNING_KEY_ALIAS"]
                keyPassword = keystoreProperties.getProperty("keyPassword")
                    ?: env["SIGNING_KEY_PASSWORD"]
            }
            // Without either source the config stays empty: assembleRelease then
            // produces the unsigned APK that the CI job refuses to ship.
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("release")
        }
        debug {
            isMinifyEnabled = false
            isDebuggable = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
        freeCompilerArgs += listOf("-opt-in=kotlin.RequiresOptIn")
    }

    composeOptions {
        kotlinCompilerExtensionVersion = "2024.09.00"
    }

    packaging {
        resources.excludes += "META-INF/*.kotlin_module"
        resources.excludes += "META-INF/INDEX.LIST"
        resources.excludes += "META-INF/versions/9/OSGI-INF/MANIFEST.MF"
    }

    buildFeatures {
        compose = true
        viewBinding = true
        buildConfig = true
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all { test ->
                test.dependsOn(extractConscryptNative)
                test.jvmArgs("-Djava.library.path=${conscryptJniDir.get().asFile.absolutePath}")
            }
        }
    }
}

dependencies {
    // Android / Core
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.core:core-ktx:1.13.1")

    // Compose BOM
    implementation(platform("androidx.compose:compose-bom:2024.09.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.4")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.4")
    implementation("androidx.lifecycle:lifecycle-livedata-ktx:2.8.4")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.4")

    // Room
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    kapt("androidx.room:room-compiler:2.6.1")

    // DataStore - real on-disk persistence for scalar settings (T-013).
    // The in-memory MutableStateFlow in SettingsStore could not satisfy
    // "the persisted port survives a process restart".
    implementation("androidx.datastore:datastore-preferences-core:1.1.1")
    implementation("androidx.datastore:datastore-core-okio:1.1.1")

    // Ktor
    implementation("io.ktor:ktor-server-core:3.0.3")
    implementation("io.ktor:ktor-server-cio:3.0.3")
    implementation("io.ktor:ktor-server-content-negotiation:3.0.3")
    implementation("io.ktor:ktor-server-status-pages:3.0.3")
    implementation("io.ktor:ktor-server-auth:3.0.3")
    implementation("io.ktor:ktor-server-auth-jwt:3.0.3")
    implementation("io.ktor:ktor-client-core:3.0.3")
    implementation("io.ktor:ktor-client-cio:3.0.3")
    implementation("io.ktor:ktor-client-content-negotiation:3.0.3")
    implementation("io.ktor:ktor-serialization-kotlinx:3.0.3")
    implementation("io.ktor:ktor-serialization-kotlinx-json:3.0.3")
    implementation("io.ktor:ktor-client-auth:3.0.3")

    // kotlinx.serialization
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-protobuf:1.7.3")

    // Coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.8.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    // OkHttp
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.squareup.okhttp3:logging-interceptor:4.12.0")

    // Bouncy Castle
    implementation("org.bouncycastle:bcprov-jdk18on:1.78.1")
    implementation("org.bouncycastle:bcpkix-jdk18on:1.78.1")

    // Jackson
    implementation("com.fasterxml.jackson.core:jackson-core:2.18.0")
    implementation("com.fasterxml.jackson.core:jackson-databind:2.18.0")
    implementation("com.fasterxml.jackson.module:jackson-module-kotlin:2.18.0")
    implementation("com.fasterxml.jackson.datatype:jackson-datatype-jsr310:2.18.0")

    // Typesafe Config
    implementation("com.typesafe:config:1.4.3")

    // Guava
    implementation("com.google.guava:guava:33.3.1-android")

    // Logging
    implementation("org.slf4j:slf4j-api:2.0.16")
    implementation("ch.qos.logback:logback-classic:1.5.17")
    // implementation("com.github.tony19:logback-android-core:3.0.0") // Not in standard repos

    // Testing
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.junit.jupiter:junit-jupiter:5.11.0")
    testImplementation("androidx.test:core:1.6.1")
    testImplementation("org.robolectric:robolectric:4.14.1")
    // Conscrypt uber jar ships the linux-aarch_64 native that Robolectric's shaded
    // copy lacks; without it Robolectric fails on ARM64 hosts with UnsatisfiedLinkError.
    testImplementation("org.conscrypt:conscrypt-openjdk-uber:$conscryptVersion")
    androidTestImplementation("androidx.test:runner:1.6.0")
    androidTestImplementation("androidx.test:rules:1.6.0")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")
    androidTestImplementation("org.robolectric:robolectric:4.11")
    testImplementation("com.google.truth:truth:1.1.5")
}

tasks.withType(org.jetbrains.kotlin.gradle.tasks.KotlinCompile::class.java).configureEach {
    kotlinOptions {
        jvmTarget = "17"
    }
}