plugins {
    id("org.jetbrains.kotlin.jvm")
}
kotlin { jvmToolchain(17) }
dependencies { testImplementation("junit:junit:4.13.2") }

 // Run only explicitly for synthetic local LLM QA; normal unit tests do not invoke native code.
tasks.register<JavaExec>("exportEvidenceFixtures") {
    dependsOn("testClasses")
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.dpsmpx.dpcall.archive.EvidenceSelectionFixtures")
    val output = layout.buildDirectory.file("evidence-fixtures.tsv")
    args("export", output.get().asFile.absolutePath)
    outputs.file(output)
    doFirst { output.get().asFile.parentFile.mkdirs() }
}
tasks.register<JavaExec>("evaluateEvidenceFixtures") {
    dependsOn("testClasses")
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.dpsmpx.dpcall.archive.EvidenceSelectionFixtures")
    args("evaluate", layout.buildDirectory.file("evidence-responses.tsv").get().asFile.absolutePath,
        layout.buildDirectory.file("evidence-evaluation.tsv").get().asFile.absolutePath)
}

tasks.register<JavaExec>("exportRankedEvidenceFixtures") {
    dependsOn("testClasses")
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.dpsmpx.dpcall.archive.EvidenceSelectionFixtures")
    val output = layout.buildDirectory.file("ranked-evidence-fixtures.tsv")
    val mapping = layout.buildDirectory.file("ranked-evidence-mapping.tsv")
    args("export-ranked", output.get().asFile.absolutePath, mapping.get().asFile.absolutePath)
    outputs.files(output, mapping)
    doFirst { output.get().asFile.parentFile.mkdirs() }
}
tasks.register<JavaExec>("evaluateRankedEvidenceFixtures") {
    dependsOn("testClasses")
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.dpsmpx.dpcall.archive.EvidenceSelectionFixtures")
    args("evaluate-ranked", layout.buildDirectory.file("ranked-evidence-responses.tsv").get().asFile.absolutePath,
        layout.buildDirectory.file("ranked-evidence-evaluation.tsv").get().asFile.absolutePath)
}

// Host-only measurement, separate from unit tests and Android device acceptance.
tasks.register<JavaExec>("benchmarkTranscriptPrefixes") {
    dependsOn("testClasses")
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.dpsmpx.dpcall.archive.TranscriptPrefixBenchmark")
    maxHeapSize = "512m"
}

tasks.register<JavaExec>("benchmarkTranscriptFuzzy") {
    dependsOn("testClasses")
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.dpsmpx.dpcall.archive.TranscriptPrefixBenchmark")
    args("--fuzzy")
    maxHeapSize = "512m"
}
