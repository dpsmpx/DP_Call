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
