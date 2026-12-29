plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "ai.victorious.filemanager"
    compileSdk = 37

    defaultConfig {
        applicationId = "ai.victorious.filemanager"
        minSdk = 26
        targetSdk = 35
        versionCode = 2
        versionName = "0.1.1"
        // Optional signing-cert pins for bridge callers, e.g.
        // -PfleetCallerCertPins="ai.droidcommand.app=<sha256hex>;ai.droidcommand.app.debug=<sha256hex>"
        // Empty (default) = package-name allowlist only. See docs/FLEET_BRIDGE.md.
        val pins = (project.findProperty("fleetCallerCertPins") as String?).orEmpty().replace("\"", "")
        buildConfigField("String", "FLEET_CALLER_CERT_PINS", "\"$pins\"")
        // Cloud OAuth public client IDs. Supplied at build time via -P props or env; empty default.
        // NEVER commit real IDs. See docs/CLOUD.md.
        fun cfg(name: String, prop: String): String =
            (System.getenv(prop) ?: (project.findProperty(prop) as String?)).orEmpty().replace("\"", "")
        buildConfigField("String", "GDRIVE_CLIENT_ID", "\"${cfg("gdriveClientId", "gdriveClientId")}\"")
        buildConfigField("String", "DROPBOX_APP_KEY", "\"${cfg("dropboxAppKey", "dropboxAppKey")}\"")
        buildConfigField("String", "ONEDRIVE_CLIENT_ID", "\"${cfg("onedriveClientId", "onedriveClientId")}\"")
        // Custom-scheme OAuth redirect. Overridable (e.g. Google needs the reversed client-ID
        // scheme: -PoauthRedirectScheme=com.googleusercontent.apps.XXXX). See docs/CLOUD.md.
        val oauthScheme = (project.findProperty("oauthRedirectScheme") as String?)?.trim().takeUnless { it.isNullOrEmpty() }
            ?: "ai.victorious.filemanager"
        manifestPlaceholders["oauthRedirectScheme"] = oauthScheme
        buildConfigField("String", "OAUTH_REDIRECT_SCHEME", "\"$oauthScheme\"")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }


    // File-Manager-only debug key when DEBUG_KEYSTORE_* env/properties are set.
    // Falls back to the Android default debug keystore otherwise (local without secrets).
    // Never use /workspace/fleet-signing — that is a shared fleet key.
    signingConfigs {
        getByName("debug") {
            val storePath = (
                System.getenv("DEBUG_KEYSTORE_FILE")
                    ?: (project.findProperty("DEBUG_KEYSTORE_FILE") as String?)
            )?.trim().orEmpty()
            val storePass = (
                System.getenv("DEBUG_KEYSTORE_PASSWORD")
                    ?: (project.findProperty("DEBUG_KEYSTORE_PASSWORD") as String?)
            )?.trim().orEmpty()
            val alias = (
                System.getenv("DEBUG_KEY_ALIAS")
                    ?: (project.findProperty("DEBUG_KEY_ALIAS") as String?)
            )?.trim().orEmpty()
            val keyPass = (
                System.getenv("DEBUG_KEY_PASSWORD")
                    ?: (project.findProperty("DEBUG_KEY_PASSWORD") as String?)
            )?.trim().orEmpty()
            val store = if (storePath.isNotEmpty()) file(storePath) else null
            if (store != null && store.isFile && storePass.isNotEmpty() && alias.isNotEmpty() && keyPass.isNotEmpty()) {
                storeFile = store
                storePassword = storePass
                keyAlias = alias
                keyPassword = keyPass
                println("signing: using VictorFiles debug keystore at ${store.absolutePath}")
            } else {
                println("signing: DEBUG_KEYSTORE_* not fully set; using Android default debug key")
            }
        }

        // File-Manager-only release key (alias `fmrelease`, see docs/SIGNING.md). Created only when
        // ALL of RELEASE_KEYSTORE_FILE / RELEASE_KEYSTORE_PASSWORD / RELEASE_KEY_ALIAS /
        // RELEASE_KEY_PASSWORD are set (env vars or -P properties) and the keystore file exists.
        // Otherwise no `release` signingConfig exists and the release build type keeps AGP's
        // default (unsigned) behaviour, so forks and local builds without secrets still configure.
        // Never point this at /workspace/fleet-signing. Never print the passwords.
        fun releaseSecret(name: String): String =
            (System.getenv(name) ?: (project.findProperty(name) as String?))?.trim().orEmpty()
        val releaseStorePath = releaseSecret("RELEASE_KEYSTORE_FILE")
        val releaseStorePass = releaseSecret("RELEASE_KEYSTORE_PASSWORD")
        val releaseAlias = releaseSecret("RELEASE_KEY_ALIAS")
        val releaseKeyPass = releaseSecret("RELEASE_KEY_PASSWORD")
        val releaseStore = if (releaseStorePath.isNotEmpty()) file(releaseStorePath) else null
        if (releaseStore != null && releaseStore.isFile && releaseStorePass.isNotEmpty() &&
            releaseAlias.isNotEmpty() && releaseKeyPass.isNotEmpty()
        ) {
            create("release") {
                storeFile = releaseStore
                storePassword = releaseStorePass
                keyAlias = releaseAlias
                keyPassword = releaseKeyPass
            }
            println("signing: using VictorFiles release keystore at ${releaseStore.absolutePath}")
        } else {
            println("signing: RELEASE_KEYSTORE_* not fully set; release build stays unsigned")
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            signingConfig = signingConfigs.getByName("debug")
        }
        release {
            // Only when the release key above was actually configured; otherwise leave unset.
            signingConfigs.findByName("release")?.let { signingConfig = it }
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        // jadx (and its guava transitive) touch newer java.* APIs; desugaring keeps minSdk 26 safe.
        isCoreLibraryDesugaringEnabled = true
    }

    buildFeatures {
        compose = true
        buildConfig = true
        aidl = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "/META-INF/{LICENSE,LICENSE.txt,NOTICE,NOTICE.txt,DEPENDENCIES}"
            excludes += "/META-INF/{LICENSE.md,LICENSE-notice.md,NOTICE.md}"
        }
    }
}

// sshlib (My PC pane, via :core) pulls the JVM build of Tink. security-crypto already brings
// tink-android, which has the same com.google.crypto.tink classes (sshlib only needs the
// subtle Ed25519/X25519 ones), so keep one copy to avoid duplicate classes in the APK.
configurations.configureEach {
    exclude(group = "com.google.crypto.tink", module = "tink")
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation("com.google.code.gson:gson:2.13.2")
    implementation(project(":core"))
    // Includes dx and ASM core in d2j-external. Avoid duplicate definitions.
    implementation("de.femtopedia.dex2jar:dex-translator:2.4.33")
    implementation("org.ow2.asm:asm-tree:9.9") { exclude(group = "org.ow2.asm", module = "asm") }
    coreLibraryDesugaring(libs.desugar.jdk.libs)
    implementation(libs.apksig)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.window)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.libsu.core)
    implementation(libs.privkit.core)
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)
    implementation(libs.androidx.security.crypto)
    implementation(libs.zxing.core)
    implementation(libs.androidx.biometric)
    // Apache-2.0 PTY + VT100 view (jackpal/Termux modules). Falls back to the pipe shell if libtermux fails to load.
    implementation(libs.termux.terminal.emulator)
    implementation(libs.termux.terminal.view)
    implementation(libs.androidx.fragment.ktx)
    implementation(libs.okhttp)
    // Phase 12 — media viewers + widgets (all Apache-2.0)
    implementation(libs.media3.exoplayer)
    implementation(project(":ffmpeg-decoder"))
    implementation(libs.media3.ui)
    implementation(libs.media3.session)
    implementation(libs.media3.common)
    // Media Pro: RTSP / HLS / DASH streams (Apache-2.0) + SMB streaming via smbj (Apache-2.0)
    implementation(libs.media3.rtsp)
    implementation(libs.media3.hls)
    implementation(libs.media3.dash)
    implementation(libs.smbj)
    implementation(libs.glance.appwidget)
    implementation(libs.glance.material3)
    implementation(libs.androidx.documentfile)
    implementation(libs.androidx.exifinterface)
    implementation(libs.androidx.work.runtime)
    debugImplementation(libs.androidx.compose.ui.tooling)
    testImplementation(libs.junit)

    // Instrumented smoke tests (run on an emulator by the "Emulator smoke tests" CI job).
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.androidx.test.espresso.core)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

/**
 * Ships docs/MANUAL.md inside the APK as assets/help/MANUAL.md for the in-app Help screen,
 * so the manual is never copied by hand and can't drift from the repo copy.
 */
abstract class BundleManualTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val manual: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun bundle() {
        val out = outputDir.get().asFile
        out.deleteRecursively()
        val dest = out.resolve("help/MANUAL.md")
        dest.parentFile.mkdirs()
        manual.get().asFile.copyTo(dest, overwrite = true)
    }
}

val bundleManual = tasks.register<BundleManualTask>("bundleManual") {
    manual.set(rootProject.layout.projectDirectory.file("docs/MANUAL.md"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(bundleManual, BundleManualTask::outputDir)
    }
}
