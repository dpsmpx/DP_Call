import java.security.MessageDigest

plugins { id("com.android.application") }
val nativeOutput = rootProject.layout.buildDirectory.dir("llm-qa").get().asFile
val pin = "d3146f2b56c2db4711ac8391871c9e529d1946d7"
val library = nativeOutput.resolve("jniLibs/arm64-v8a/libdpcall_llm_qa.so")
val notices = nativeOutput.resolve("assets")
require(library.isFile && notices.resolve("llama-revision.txt").readText().trim() == pin)
val actual = library.inputStream().buffered().use { input ->
    val hash = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(64 * 1024)
    while (true) {
        val count = input.read(buffer)
        if (count < 0) break
        hash.update(buffer, 0, count)
    }
    hash.digest()
}
    .joinToString("") { "%02x".format(it.toInt() and 255) }
require(actual == notices.resolve("llama-sha256.txt").readText().trim())
require(notices.resolve("llama-LICENSE.txt").length() > 0)

android {
    namespace = "com.dpsmpx.dpcall.llmqa"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.dpsmpx.dpcall.llmqa"
        minSdk = 30
        targetSdk = 35
        versionCode = 1
        versionName = "0.1-qa"
        ndk { abiFilters += "arm64-v8a" }
    }
    sourceSets.getByName("main") {
        java.srcDir(rootProject.file("llm-runtime/src/main/java"))
        jniLibs.srcDir(nativeOutput.resolve("jniLibs"))
        assets.srcDir(notices)
    }
    packaging { jniLibs.keepDebugSymbols += "**/libdpcall_llm_qa.so" }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
androidComponents {
    beforeVariants(selector().withBuildType("release")) { it.enable = false }
}
