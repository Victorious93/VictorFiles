pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven(url = "https://jitpack.io")
    }
}

rootProject.name = "VictorFiles"
include(":core")
include(":app")
include(":ffmpeg-decoder")

// Shared notes engine (Wikilinks, Backlinks, Vault, NoteOps, MarkdownPreview, ForceDirected),
// compiled from the pinned Victorious93/VictorNotes submodule so both apps stay standalone.
// Clone with: git clone --recurse-submodules https://github.com/Victorious93/VictorFiles.git
val notesCoreDir = file("third_party/VictorNotes/notes-core")
check(notesCoreDir.resolve("build.gradle.kts").isFile) {
    "notes-core is missing at ${notesCoreDir.path}. Run: git submodule update --init --recursive"
}
include(":notes-core")
project(":notes-core").projectDir = notesCoreDir
