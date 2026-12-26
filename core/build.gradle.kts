plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    // Notes engine from the pinned VictorNotes submodule (third_party/VictorNotes/notes-core).
    // api: :app keeps using ai.victorious.filemanager.core.notes.* unchanged.
    api(project(":notes-core"))
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.commons.compress)
    implementation(libs.xz)
    implementation(libs.apksig)
    api(libs.smali.dexlib2)
    implementation(libs.smali.baksmali) {
        exclude(group = "com.beust", module = "jcommander")
    }
    implementation(libs.smali.smali) {
        exclude(group = "com.beust", module = "jcommander")
    }
    implementation(libs.zip4j)
    implementation(libs.commons.net)
    implementation(libs.jsch)
    // My PC pane only (SFTPv3Client, host-key pinning, Keystore-backed key auth). BSD-3-Clause.
    // The manual SFTP connections keep using JSch.
    implementation(libs.connectbot.sshlib)
    // Ed25519/Ed448 SSH keys on Android (no JDK EdDSA there); JSch's bc.* classes use it. MIT-style licence.
    implementation(libs.bouncycastle.bcprov)
    implementation(libs.smbj)
    implementation(libs.okhttp)
    implementation(libs.apache.ftpserver)
    implementation(libs.apache.sshd.core)
    implementation(libs.apache.sshd.sftp)
    implementation(libs.apache.sshd.common)
    api(libs.nanohttpd)
    // jadx: dex -> readable Java decompiler (Apache-2.0). See docs/JAVA_VIEW.md.
    implementation(libs.jadx.core)
    implementation(libs.jadx.dex.input) {
        exclude(group = "com.beust", module = "jcommander")
    }
    // RAR extraction only (UnRAR license; see docs/ARCHIVES.md). Never used to create RAR archives.
    implementation(libs.junrar)
    testImplementation(libs.junit)
    // Lets the in-process Apache SSHD test server accept Ed25519 client keys (test only).
    testImplementation(libs.i2p.eddsa)
    testImplementation(libs.okhttp.mockwebserver)
}

tasks.test {
    useJUnit()
    testLogging {
        events("passed", "skipped", "failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
