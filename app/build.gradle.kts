import java.security.MessageDigest
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.result.ResolvedArtifactResult
import org.gradle.maven.MavenModule
import org.gradle.maven.MavenPomArtifact
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.file.DirectoryProperty
import javax.xml.parsers.DocumentBuilderFactory
import java.util.zip.ZipFile
import java.util.Locale
import java.io.File

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization") version "2.0.21"
}

/** Версия Tor для сборки tor; при обновлении — и org/torproject/jni в src/tor/java. */
val TOR_ANDROID_VERSION = "0.4.9.14"
val torNative: Configuration by configurations.creating { isTransitive = false }
// Repack audited Java classes; reuse original cached AAR/JNI.
val webrtcOriginal: Configuration by configurations.creating { isTransitive = false }
val webrtcPatchAnnotations: Configuration by configurations.creating { isTransitive = false }
// Resolve SDK jars via Gradle once, rather than Robolectric runtime HTTP downloads.
val robolectricSdk: Configuration by configurations.creating { isTransitive = false }
val robolectricTargetSdk: Configuration by configurations.creating { isTransitive = false }
// Same native runtime already required transitively by Robolectric 4.14.1.
// Warm its exact artifact before the test graph, so successful bytes can be cached even on later failures.
val robolectricNativeRuntime: Configuration by configurations.creating { isTransitive = false }
tasks.register("prepareRobolectricNativeRuntime") {
    doLast {
        val jar = robolectricNativeRuntime.singleFile
        require(jar.name == "nativeruntime-dist-compat-1.0.16.jar" && jar.length() > 0)
    }
}
val robolectricDir = layout.buildDirectory.dir("robolectric-sdk")
val prepareRobolectricSdk = tasks.register<Sync>("prepareRobolectricSdk") {
    // CI may supply exact SDK jars recovered from Gradle's content-addressed cache.
    val localSdk = providers.environmentVariable("DPCALL_ROBOLECTRIC_SDK_DIR").orNull
    if(localSdk != null) {
        val expected=listOf("android-all-instrumented-11-robolectric-6757853-i7.jar", "android-all-instrumented-15-robolectric-12650502-i7.jar")
        val jars=expected.map { file(localSdk).resolve(it) }
        require(jars.all { it.isFile && it.length()>0 }) { "Incomplete local Robolectric SDK" }
        from(files(jars))
    } else from(robolectricSdk, robolectricTargetSdk)
    into(robolectricDir)
}
tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
    dependsOn(prepareRobolectricSdk)
    systemProperty("robolectric.dependency.dir", robolectricDir.get().asFile.absolutePath)
    testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}

// The same audited binary and Java worker as the standalone LLM QA harness.
val experimentalLlm = providers.gradleProperty("experimentalLlm").orNull == "true"
// Primary product is a complete default dialer. Regular debug builds exercise it.
// Release candidates are explicitly enabled until physical acceptance and release approval.
val systemDialerRelease = providers.gradleProperty("systemDialer").orNull == "true"
val systemDialerDebug = !experimentalLlm
require(!experimentalLlm || !project.hasProperty("experimentalDialer")) {
    "Build SIM dialer QA and LLM QA separately"
}
val llmQaOutput = rootProject.layout.buildDirectory.dir("llm-qa").get().asFile
if (experimentalLlm) {
    val library = llmQaOutput.resolve("jniLibs/arm64-v8a/libdpcall_llm_qa.so")
    val notices = llmQaOutput.resolve("assets")
    require(library.isFile && notices.resolve("llama-revision.txt").readText().trim() ==
        "d3146f2b56c2db4711ac8391871c9e529d1946d7")
    val digest = library.inputStream().buffered().use { input ->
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
    require(digest == notices.resolve("llama-sha256.txt").readText().trim())
    require(notices.resolve("llama-LICENSE.txt").length() > 0)
}
android {
    namespace = "com.dpsmpx.dpcall"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.dpsmpx.dpcall"
        // Os.fcntlInt is public from API 30. Only the opt-in QA build raises minSdk.
        minSdk = if (experimentalLlm) 30 else 26
        targetSdk = 35
        versionCode = 12
        versionName = "2.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Две сборки с одним идентификатором: лёгкая (standard) и с встроенным Tor для
    // сигнального канала (tor). Одна ставится поверх другой с сохранением кода и контактов.
    // F-Droid собирает только standard.
    flavorDimensions += "transport"
    productFlavors {
        create("standard") {
            dimension = "transport"
            isDefault = true
            buildConfigField("boolean", "TOR", "false")
        }
        create("tor") {
            dimension = "transport"
            buildConfigField("boolean", "TOR", "true")
        }

    }

    signingConfigs {
        // Общий отладочный ключ лежит в репозитории, чтобы сборки CI обновляли друг друга
        // без переустановки (при переустановке теряется ключ пользователя, то есть его код).
        // Ключ публичный — годится только для тестовых сборок.
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        // Релизный ключ берётся из переменных окружения (секреты GitHub Actions).
        val releaseStore = System.getenv("DPCALL_KEYSTORE_FILE")
        if (!releaseStore.isNullOrBlank()) {
            create("release") {
                storeFile = file(releaseStore)
                storePassword = System.getenv("DPCALL_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("DPCALL_KEY_ALIAS")
                keyPassword = System.getenv("DPCALL_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            buildConfigField("boolean", "EXPERIMENTAL_DIALER", systemDialerRelease.toString())
            buildConfigField("boolean", "EXPERIMENTAL_LLM", "false")
            // -PnoMinify собирает ту же версию без R8 — для сравнения при поиске ошибок.
            val minify = !project.hasProperty("noMinify")
            isMinifyEnabled = minify
            isShrinkResources = minify
            // Только ABI реальных телефонов; x86 нужен лишь эмуляторам и остаётся в debug.
            ndk {
                abiFilters += listOf("arm64-v8a", "armeabi-v7a")
            }
            // Сведения о коммите в APK зависят от способа получения исходников и мешают
            // воспроизводимой сборке (APK можно сверить со сборкой из исходников).
            vcsInfo.include = false
            // Без релизного ключа сборка подписывается общим тестовым ключом из репозитория.
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            buildConfigField("boolean", "EXPERIMENTAL_DIALER", systemDialerDebug.toString())
            isMinifyEnabled = false
            applicationIdSuffix = ".debug"
            buildConfigField("boolean", "EXPERIMENTAL_LLM", experimentalLlm.toString())
            if (experimentalLlm) ndk { abiFilters += "arm64-v8a" }
        }
    }

    // Reuse the same protected Telecom components in both product transports.
    val dialerManifest = "src/experimentalDialer/AndroidManifest.xml"
    if (systemDialerDebug) sourceSets.getByName("debug").manifest.srcFile(dialerManifest)
    if (systemDialerRelease) sourceSets.getByName("release").manifest.srcFile(dialerManifest)

    if (experimentalLlm) {
        sourceSets.getByName("debug") {
            manifest.srcFile("src/experimentalLlm/AndroidManifest.xml")
            java.srcDir(rootProject.file("llm-qa/src/main/java"))
            jniLibs.srcDir(llmQaOutput.resolve("jniLibs"))
            assets.srcDir(llmQaOutput.resolve("assets"))
        }
        packaging.jniLibs.keepDebugSymbols += "**/libdpcall_llm_qa.so"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    // Блок со списком зависимостей шифруется ключом Google и мешает воспроизводимой сборке.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    // Screenshot capture is opt-in; its source and dependencies are not resolved
    // for ordinary compilation or unit tests.
    if (project.hasProperty("screenshots")) {
        sourceSets.getByName("test").java.srcDir("src/screenshots/java")
    }
    testOptions {
        unitTests {
            // Ресурсы нужны только съёмке скриншотов для каталога (StoreScreenshotsTest).
            isIncludeAndroidResources = true
            all { test ->
                // Скриншоты снимаются отдельно: ./gradlew testStandardDebugUnitTest -Pscreenshots
                if (project.hasProperty("screenshots")) {
                    test.filter.includeTestsMatching("*StoreScreenshotsTest")
                    test.systemProperty("roborazzi.test.record", "true")
                    test.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
                    test.maxHeapSize = "3g"
                } else {
                    test.exclude("**/StoreScreenshotsTest*")
                }
            }
        }
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(project(":archive-core"))
    // Local speech recognition; model weights are installed explicitly, never bundled.
    implementation("com.alphacephei:vosk-android:0.3.75")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.core:core-telecom:1.0.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.activity:activity-compose:1.9.3")

    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("androidx.datastore:datastore-preferences:1.1.1")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    webrtcOriginal("io.getstream:stream-webrtc-android:1.3.10@aar")
    webrtcPatchAnnotations("androidx.annotation:annotation-jvm:1.9.1")
    implementation("androidx.annotation:annotation:1.9.1")
    // Сигналинг через релеи Nostr: WebSocket и ключи secp256k1
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("fr.acinq.secp256k1:secp256k1-kmp-jni-android:0.16.0")
    // Tor для сигнального канала — только в сборке tor (Guardian Project, BSD-3):
    // нативная libtor.so из AAR (см. extractTorNative), обёртка TorService — в src/tor/java.
    torNative("info.guardianproject:tor-android:$TOR_ANDROID_VERSION@aar")
    "torImplementation"("info.guardianproject:jtorctl:0.4.5.7")
    // Мосты Tor (obfs4, webtunnel, snowflake, meek): Lyrebird и Snowflake от Guardian Project.
    // One Go runtime per APK: Tor binds room transport and IPtProxy into the same AAR.
    "standardImplementation"(files("../carrier/mobile.aar"))
    "torImplementation"(files("../carrier/mobile-tor.aar"))
    // QR-коды: показ своего кода и сканирование кода собеседника
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")

    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")

    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("fr.acinq.secp256k1:secp256k1-kmp-jni-jvm:0.16.0")
    // Съёмка скриншотов для страницы приложения на JVM, без эмулятора
    testImplementation("org.robolectric:robolectric:4.14.1")
    robolectricSdk("org.robolectric:android-all-instrumented:11-robolectric-6757853-i7")
    // Robolectric may load the target platform resources in addition to the test SDK.
    robolectricTargetSdk("org.robolectric:android-all-instrumented:15-robolectric-12650502-i7")
    robolectricNativeRuntime("org.robolectric:nativeruntime-dist-compat:1.0.16")
    if (project.hasProperty("screenshots")) {
        testImplementation("io.github.takahirom.roborazzi:roborazzi:1.43.1")
        testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.43.1")
    }
    testImplementation(platform("androidx.compose:compose-bom:2024.10.01"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")
}

// Нативный Tor из AAR tor-android. Java-классы AAR не используются: они собраны под
// Java 24 и compileSdk 37, которые наш набор инструментов не принимает. Обёртка
// TorService (BSD-3) лежит исходником в src/tor/java и собирается вместе с приложением.
val extractTorNative = tasks.register<Sync>("extractTorNative") {
    from({ zipTree(torNative.singleFile) }) {
        include("jni/*/libtor.so")
        eachFile { path = path.removePrefix("jni/") }
    }
    includeEmptyDirs = false
    into(layout.buildDirectory.dir("generated/torJni"))
}
android.sourceSets.getByName("tor").jniLibs.srcDir(layout.buildDirectory.dir("generated/torJni"))
tasks.configureEach {
    if (name.startsWith("mergeTor") && name.endsWith("JniLibFolders")) dependsOn(extractTorNative)
}

// Go-библиотеки комнат и мостов храним сжатыми в обеих сборках.
androidComponents {
    if (experimentalLlm) beforeVariants(selector().withBuildType("release")) { it.enable = false }
    onVariants(selector().all()) { variant ->
        variant.packaging.jniLibs.useLegacyPackaging.set(true)
    }
}

// Build-specific offline About inventory. Maven metadata is descriptive, not a legal
// certification; missing declarations remain explicitly unverified.
abstract class GenerateAboutNotices : DefaultTask() {
    @get:OutputDirectory abstract val destination: DirectoryProperty
}
androidComponents.onVariants(androidComponents.selector().all()) { variant ->
    val capital=variant.name.replaceFirstChar{it.uppercaseChar()}
    val runtime=configurations.named(variant.name+"RuntimeClasspath")
    val tor=variant.productFlavors.any{it.second=="tor"}
    val task=tasks.register<GenerateAboutNotices>("generate"+capital+"AboutNotices") {
        destination.set(layout.buildDirectory.dir("generated/about/"+variant.name))
        // Track the actual artifact set. Do not query unchanged Maven metadata
        // or redownload native artifacts on every incremental build.
        inputs.files(runtime,webrtcOriginal)
        if(tor)inputs.files(torNative)
        inputs.files(rootProject.file("LICENSE"),rootProject.file("LICENSES/MIT-DP-Call.txt"),
            rootProject.file("third_party/webrtc-java-patch/LICENSE.GetStream"))
        if(tor)inputs.file(file("src/tor/TOR-ANDROID-LICENSE"))
        inputs.property("aboutVariant",variant.name)
        inputs.property("experimentalLlm",experimentalLlm)
        inputs.property("runtimeComponents",runtime.map{cfg->cfg.incoming.resolutionResult.allComponents
            .map{it.id.displayName}.sorted()})
        doLast {
            val root=destination.get().asFile
            root.deleteRecursively();root.mkdirs()
            val about=root.resolve("about");about.mkdirs()
            val modules=runtime.get().incoming.resolutionResult.allComponents
                .mapNotNull{it.id as? ModuleComponentIdentifier}
                .distinctBy{it.displayName}.sortedBy{it.displayName}
            val poms=project.dependencies.createArtifactResolutionQuery()
                .forComponents(modules)
                .withArtifacts(MavenModule::class.java,MavenPomArtifact::class.java).execute()
            val licenses=mutableMapOf<String,String>()
            val factory=DocumentBuilderFactory.newInstance().apply{
                setFeature("http://apache.org/xml/features/disallow-doctype-decl",true)
                setFeature("http://xml.org/sax/features/external-general-entities",false)
                setFeature("http://xml.org/sax/features/external-parameter-entities",false)
                isExpandEntityReferences=false
            }
            for(component in poms.resolvedComponents){
                val pom=component.getArtifacts(MavenPomArtifact::class.java)
                    .filterIsInstance<ResolvedArtifactResult>().firstOrNull()?.file?:continue
                val declared=runCatching{
                    require(pom.length()<=2L*1024*1024)
                    val doc=factory.newDocumentBuilder().parse(pom)
                    val children=doc.documentElement.childNodes
                    val node=(0 until children.length).map{children.item(it)}
                        .filterIsInstance<org.w3c.dom.Element>().firstOrNull{it.tagName=="licenses"}
                    if(node==null)emptyList() else {
                        val entries=node.getElementsByTagName("license")
                        (0 until entries.length).mapNotNull { i ->
                            val item=entries.item(i) as org.w3c.dom.Element
                            val name=item.getElementsByTagName("name").item(0)?.textContent?.trim().orEmpty()
                            val url=item.getElementsByTagName("url").item(0)?.textContent?.trim().orEmpty()
                            listOf(name,url).filter{it.isNotBlank()}.joinToString(" — ").take(1024).ifBlank{null}
                        }
                    }
                }.getOrDefault(emptyList())
                if(declared.isNotEmpty())licenses[component.id.displayName]=declared.joinToString("; ")
            }
            fun fallback(id:ModuleComponentIdentifier):String?=when{
                id.group.startsWith("androidx.")->"Apache-2.0 (AndroidX project)"
                id.group=="org.jetbrains.kotlin"||id.group=="org.jetbrains.kotlinx"->"Apache-2.0 (Kotlin project)"
                id.group=="com.squareup.okhttp3"||id.group=="com.squareup.okio"->"Apache-2.0 (Square project)"
                id.group=="com.alphacephei"&&id.module=="vosk-android"->"Apache-2.0 (Vosk API)"
                id.group=="com.google.zxing"||id.group=="com.journeyapps"->"Apache-2.0 (ZXing project)"
                else->null
            }
            about.resolve("maven.txt").writeText(buildString{
                appendLine("Resolved runtime module graph — "+variant.name)
                appendLine("POM declarations; fallback project attribution where explicit. Missing metadata is not a license grant.")
                for(id in modules){
                    appendLine();appendLine(id.displayName)
                    appendLine(licenses[id.displayName]?:fallback(id)?.let{"UNVERIFIED POM — "+it}?:"UNVERIFIED — no direct license metadata")
                }
                appendLine();appendLine("Local / repacked artifacts (not represented by Maven component IDs):")
                appendLine("io.getstream:stream-webrtc-android:1.3.10 — Apache-2.0 wrapper; upstream WebRTC BSD-3-Clause and bundled third-party notices")
                appendLine("carrier/mobile"+(if(tor)"-tor" else "")+".aar — see carrier-licenses.txt for actual Go dependency notices")
                if(tor)appendLine("info.guardianproject:tor-android:"+TOR_ANDROID_VERSION+" — Tor BSD-3-Clause; see native notices")
                if(experimentalLlm&&variant.buildType=="debug")appendLine("llama.cpp / ggml — MIT; pinned experimental native backend, see llama-LICENSE.txt")
            })
            about.resolve("coverage.tsv").bufferedWriter().use{out->
                out.appendLine("kind\tcomponent\tstatus")
                for(id in modules)out.appendLine("maven\t"+id.displayName+"\t"+
                    (if(id.displayName in licenses)"POM_DECLARED" else "UNVERIFIED_POM"))
            }
            // Exact source notices from repository and already resolved binary archives.
            rootProject.file("LICENSE").copyTo(about.resolve("project-GPL-3.0.txt"),overwrite=true)
            rootProject.file("LICENSES/MIT-DP-Call.txt").copyTo(about.resolve("historical-MIT.txt"),overwrite=true)
            rootProject.file("third_party/webrtc-java-patch/LICENSE.GetStream").copyTo(about.resolve("getstream.txt"),overwrite=true)
            if(tor)file("src/tor/TOR-ANDROID-LICENSE").copyTo(about.resolve("tor-wrapper.txt"),overwrite=true)
            val binaryFiles=(runtime.get().incoming.artifacts.artifactFiles.files+
                webrtcOriginal.files+(if(tor)torNative.files else emptySet())).filter{it.isFile&&(it.extension=="aar"||it.extension=="jar")}
                .sortedBy{it.name}
            var copied=0L
            val limit=16L*1024*1024
            val temp=temporaryDir
            val coverage=about.resolve("coverage.tsv")
            coverage.appendText("native\tWebRTC bundled native third-party notices\tREVIEW_REQUIRED\n"+
                "native\tVosk and JNA bundled native third-party notices\tREVIEW_REQUIRED\n"+
                "native\tGo runtime and gomobile generated binding graph\tREVIEW_REQUIRED\n")
            if(tor)coverage.appendText("native\tTor Android native dependencies and bridges\tREVIEW_REQUIRED\n")
            if(experimentalLlm&&variant.buildType=="debug")coverage.appendText("native\tllama.cpp and ggml native third-party notices\tREVIEW_REQUIRED\n")
            about.resolve("binary-notices.txt").bufferedWriter().use{out->
                out.appendLine("Original LICENSE / NOTICE / COPYING / COPYRIGHT / THIRD_PARTY files, including nested AAR classes.jar and libs/*.jar.")
                val seen=HashSet<String>()
                fun scan(binary:File,label:String,depth:Int):Int{
                    var found=0
                    ZipFile(binary).use{zip->
                        for(entry in zip.entries().asSequence().filter{!it.isDirectory}.sortedBy{it.name}){
                            val n=entry.name.substringAfterLast('/').uppercase(Locale.ROOT)
                            val entryLabel=label+" / "+entry.name
                            val notice=n.startsWith("LICENSE")||n.startsWith("NOTICE")||n.startsWith("COPYING")||
                                n.startsWith("COPYRIGHT")||n.startsWith("THIRD_PARTY")||n=="PATENTS"||n=="AUTHORS"||
                                n=="AL2.0"||n=="LGPL2.1"||n=="DEPENDENCIES"
                            if(notice){
                                if(entry.size !in 1L..(2L*1024*1024)){
                                    out.appendLine("UNVERIFIED — empty or oversized notice: "+entryLabel)
                                    coverage.appendText("binary\t"+entryLabel+"\tUNVERIFIED_SIZE\n")
                                    continue
                                }
                                val bytes=zip.getInputStream(entry).use{it.readNBytes((entry.size+1).toInt())}
                                require(bytes.size.toLong()==entry.size)
                                val digest=MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(""){"%02x".format(it.toInt() and 255)}
                                out.appendLine();out.appendLine(entryLabel)
                                if(digest in seen){
                                    out.appendLine("Identical notice already included; SHA-256 "+digest)
                                }else if(entry.size>limit-copied){
                                    out.appendLine("UNVERIFIED — notice exceeds aggregate limit")
                                    coverage.appendText("binary\t"+entryLabel+"\tUNVERIFIED_LIMIT\n")
                                    continue
                                }else{
                                    seen.add(digest);copied+=bytes.size
                                    out.appendLine("SHA-256 "+digest);out.appendLine(String(bytes,Charsets.UTF_8))
                                }
                                found++
                            }else if(depth==0&&entry.name.endsWith(".jar",ignoreCase=true)){
                                if(entry.size !in 1L..(128L*1024*1024)){
                                    coverage.appendText("binary\t"+entryLabel+"\tUNVERIFIED_NESTED_SIZE\n");continue
                                }
                                val nested=File.createTempFile("about-nested-",".jar",temp)
                                try{
                                    zip.getInputStream(entry).use{input->
                                        nested.outputStream().use{target->
                                            val buffer=ByteArray(32768)
                                            var count=0L
                                            while(true){
                                                val read=input.read(buffer);if(read<0)break
                                                count+=read;require(count<=entry.size);target.write(buffer,0,read)
                                            }
                                            require(count==entry.size)
                                        }
                                    }
                                    found+=scan(nested,entryLabel,depth+1)
                                }finally{nested.delete()}
                            }
                        }
                    }
                    coverage.appendText("binary\t"+label+"\t"+(if(found>0)"NOTICE_FOUND" else "NO_EMBEDDED_NOTICE")+"\n")
                    return found
                }
                for(binary in binaryFiles)scan(binary,binary.name,0)
            }
        }
    }
    variant.sources.assets?.addGeneratedSourceDirectory(task,GenerateAboutNotices::destination)
}

val webrtcPatchDir = layout.buildDirectory.dir("webrtc-java-patch")
val extractWebrtcClasses = tasks.register<Sync>("extractWebrtcClasses") {
    from({ zipTree(webrtcOriginal.singleFile) }) { include("classes.jar") }
    into(webrtcPatchDir.map { it.dir("original") })
}
val compileWebrtcPatch = tasks.register<JavaCompile>("compileWebrtcPatch") {
    dependsOn(extractWebrtcClasses)
    source(rootProject.file("third_party/webrtc-java-patch/src"))
    classpath = files(webrtcPatchDir.map { it.file("original/classes.jar") },
        providers.provider { android.bootClasspath }, webrtcPatchAnnotations)
    destinationDirectory.set(webrtcPatchDir.map { it.dir("classes") })
    sourceCompatibility = "11"
    targetCompatibility = "11"
    options.encoding = "UTF-8"
    options.compilerArgs.add("-proc:none")
}
val patchedWebrtcClasses = tasks.register<Jar>("patchedWebrtcClasses") {
    dependsOn(compileWebrtcPatch)
    archiveFileName.set("classes.jar")
    destinationDirectory.set(webrtcPatchDir.map { it.dir("patched") })
    from({ zipTree(webrtcPatchDir.get().file("original/classes.jar").asFile) }) {
        exclude("META-INF/MANIFEST.MF")
        exclude("org/webrtc/audio/JavaAudioDeviceModule.class",
            "org/webrtc/audio/JavaAudioDeviceModule\$*.class",
            "org/webrtc/audio/WebRtcAudioRecord.class",
            "org/webrtc/audio/WebRtcAudioRecord\$*.class")
    }
    from(compileWebrtcPatch.flatMap { it.destinationDirectory })
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
    duplicatesStrategy = DuplicatesStrategy.FAIL
}
val patchedWebrtcAar = tasks.register<Zip>("patchedWebrtcAar") {
    dependsOn(patchedWebrtcClasses)
    archiveFileName.set("stream-webrtc-android-1.3.10-dpcall.aar")
    destinationDirectory.set(webrtcPatchDir.map { it.dir("aar") })
    from({ zipTree(webrtcOriginal.singleFile) }) { exclude("classes.jar") }
    from(patchedWebrtcClasses.flatMap { it.archiveFile })
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
    duplicatesStrategy = DuplicatesStrategy.FAIL
}
dependencies {
    implementation(files(patchedWebrtcAar.flatMap { it.archiveFile }).builtBy(patchedWebrtcAar))
}
