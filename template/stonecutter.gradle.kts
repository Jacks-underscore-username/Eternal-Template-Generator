import org.gradle.api.DefaultTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations
import com.author.example_mod.eternal.N2Wrapper
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

plugins {
    id("dev.kikugie.stonecutter") version "0.7.10"
    id("dev.architectury.loom") version "1.11-SNAPSHOT" apply false
    id("me.modmuss50.mod-publish-plugin") version "0.5.+" apply false
    id("architectury-plugin") version "3.4-SNAPSHOT" apply false
    id("com.dorongold.task-tree") version "4.0.1"
}

// $start stonecutter-active
// $end stonecutter-active

abstract class RunClientForVersionTask
    @Inject
    constructor(
        private val execOperations: ExecOperations,
    ) : DefaultTask() {
        @get:Input
        var version: String = ""

        @get:Input
        var isFirstRun: Boolean = false

        init {
            group = "eternal-impl"
        }

        @TaskAction
        fun runClient() {
            val taskPath = ":$version:runClient"

            val sharedLogDir =
                project.layout.buildDirectory
                    .dir("logs")
                    .get()
                    .asFile
            if (!sharedLogDir.exists()) {
                sharedLogDir.mkdirs()
            }

            val subLogDir =
                project.layout.buildDirectory
                    .dir("../versions/$version/build/logs")
                    .get()
                    .asFile
            if (!subLogDir.exists()) {
                subLogDir.mkdirs()
            }

            if (isFirstRun) {
                project.logger.lifecycle("Performing initial log directory cleanup.")
                for (file in sharedLogDir.listFiles() ?: emptyArray()) {
                    val fileName = file.name
                    if (fileName.contains("latest_")) {
                        val newFileName = fileName.substring(7)
                        project.logger.lifecycle("Renamed $fileName to $newFileName")
                        file.renameTo(File(sharedLogDir, newFileName))
                    }
                }
            }
            for (file in subLogDir.listFiles() ?: emptyArray()) {
                val fileName = file.name
                if (fileName.contains("latest_")) {
                    val newFileName = fileName.substring(7)
                    project.logger.lifecycle("Renamed $fileName to $newFileName")
                    file.renameTo(File(subLogDir, newFileName))
                }
            }

            val timestamp = SimpleDateFormat("yyyy.MM.dd_HH.mm.ss").format(Date())
            val currentLogFileName = "latest_runClient_${version}_$timestamp.log"
            val actualSharedLogFile = File(sharedLogDir, currentLogFileName)

            project.logger.lifecycle("--- Starting client task: $taskPath ---")
            project.logger.lifecycle("--- Logging output to: ${actualSharedLogFile.absolutePath} ---")

            val outputStream = ByteArrayOutputStream()
            val errorStream = ByteArrayOutputStream()

            try {
                execOperations
                    .exec {
                        workingDir = project.rootDir
                        commandLine(
                            "${project.gradle.gradleHomeDir}/bin/gradle",
                            taskPath,
                            "--console=plain",
                            "--info",
                            "--stacktrace",
                        )
                        standardOutput = outputStream
                        errorOutput = errorStream
                        isIgnoreExitValue = true
                    }.assertNormalExitValue()

                actualSharedLogFile.writeBytes(outputStream.toByteArray())
                if (errorStream.size() > 0) {
                    actualSharedLogFile.appendBytes("\n--- ERROR OUTPUT ---\n".toByteArray())
                    actualSharedLogFile.appendBytes(errorStream.toByteArray())
                }

                project.logger.lifecycle("--- Finished client task: $taskPath successfully ---")
            } catch (e: Exception) {
                actualSharedLogFile.writeBytes(outputStream.toByteArray())
                if (errorStream.size() > 0) {
                    actualSharedLogFile.appendBytes("\n--- ERROR OUTPUT ---\n".toByteArray())
                    actualSharedLogFile.appendBytes(errorStream.toByteArray())
                }
                project.logger.error("Client '$taskPath' failed or exited with an error: ${e.message}")
            }

            File(subLogDir, currentLogFileName).writeBytes(actualSharedLogFile.readBytes())
        }
    }

var lastRunTaskName: String? = null
var taskCounter = 0
val totalTaskCount = stonecutter.versions.size

val sortedStonecutterVersions = stonecutter.versions.map { version -> version.project }.sorted()

for (stonecutterVersion in sortedStonecutterVersions.reversed()) {
    val isFirst = taskCounter == 0
    taskCounter++
    val currentTaskName = "runAllClientsSequentially $stonecutterVersion ($taskCounter-$totalTaskCount)"


    val realLastTaskName = lastRunTaskName
    val lastTask = if (realLastTaskName == null) null else tasks.named(realLastTaskName)

    tasks.register<RunClientForVersionTask>(currentTaskName) {
        group = "eternal-impl"
        version = stonecutterVersion
        isFirstRun = isFirst

        if (lastTask != null) {
            dependsOn(lastTask)
        }
    }

    lastRunTaskName = currentTaskName
}

if (lastRunTaskName != null) {
    tasks.register("runAllClientsSequentially") {
        group = "eternal"
        description = "Runs all Minecraft clients for all Stonecutter versions sequentially."
        dependsOn(tasks.named(lastRunTaskName!!))
    }
}

val checkReflectionGetInputsTask = tasks.register("checkReflection-getInputs") {
    group = "eternal-impl"
    val subTasks = sortedStonecutterVersions.map { version -> tasks.getByPath(":${version}:checkReflection $version") }
    doLast {
        val userInput: String
        if (project.hasProperty("target")) {
            userInput = project.property("target") as String
        } else {
            println("Please enter the reflection input (e.g., 'FIND STATIC_METHOD net.minecraft.text.Text net.minecraft.text.Text String'):")
            userInput = System.`in`.bufferedReader().readLine().trim()
        }

        tasks.getByName("checkReflection").extra.set("input", userInput)

        for (task in subTasks)
            task.extra.set("input", userInput)
    }
}

tasks.register("checkReflectionCached") {
    group = "eternal-impl"
    description = "Uses the `reflectionData.jsonl` data instead of querying it anew"
    onlyIf {
        File(project.projectDir, "reflectionData.jsonl").exists()
    }
}

tasks.register("checkReflectionFresh") {
    group = "eternal-impl"
    description = "Grabs the data fresh from each version, will take a lot longer but doesn't need cached data"
    onlyIf {
        !File(project.projectDir, "reflectionData.jsonl").exists()
    }
    for (version in sortedStonecutterVersions)
        tasks.getByPath(":${version}:checkReflection $version")
            .dependsOn(tasks.getByPath(":${version}:build"), checkReflectionGetInputsTask)
    val tasks = sortedStonecutterVersions.map { version -> tasks.getByPath(":${version}:checkReflection $version") }
    dependsOn(checkReflectionGetInputsTask, tasks)
    doLast {
        val results = tasks.map { task -> task.extra.get("output").toString() }
        val uniqueResults = HashMap<String, ArrayList<String>>()
        for ((index, result) in results.withIndex()) {
            val version = sortedStonecutterVersions[index]
            uniqueResults[result]?.add(version)
            if (!uniqueResults.contains(result))
                uniqueResults[result] = arrayListOf(version)
        }
        println("Results for '${this.extra.get("input")}'")
        for (entry in uniqueResults)
            println(entry.value.joinToString(", ") + ":\n" + entry.key)
    }
}

tasks.register("checkReflection") {
    group = "eternal"
    description = "Checks for existence of classes, fields, and methods."
    dependsOn("checkReflectionCached", "checkReflectionFresh")
}

val buildReflectionInitTask = tasks.register("buildReflectionInit") {
    group = "eternal-impl"
    doLast {
        N2Wrapper(java.nio.file.Path.of(project.projectDir.path, "reflectionData.${N2Wrapper.getExtension()}"))
    }
}

val buildReflectionScanTask = tasks.register("buildReflectionScan") {
    group = "eternal-impl"
    val subTasks =
        sortedStonecutterVersions.reversed()
            .mapIndexed { index, version -> tasks.getByPath(":${version}:buildReflectionScan $version (${index + 1}-${sortedStonecutterVersions.size})") }
    var lastTask: Task? = null
    for (task in subTasks) {
        if (lastTask != null)
            task.dependsOn(lastTask)
        lastTask = task
    }
    dependsOn(subTasks)
}

tasks.register("buildReflection") {
    group = "eternal"
    description = "Generates a file with all of the classes for far, far faster reflection checking."
    val subTasks =
        sortedStonecutterVersions.reversed()
            .mapIndexed { index, version -> tasks.getByPath(":${version}:buildReflectionEncode $version (${index + 1}-${sortedStonecutterVersions.size})") }
    var lastTask: Task? = null
    for (task in subTasks) {
        task.dependsOn(buildReflectionScanTask)
        if (lastTask != null)
            task.dependsOn(lastTask)
        lastTask = task
    }
    dependsOn(buildReflectionInitTask)
    dependsOn(subTasks)
}

tasks.register("verifyReflection") {
    group = "eternal"
    description = "Verifies that reflectionData.n2 matches freshly-scanned classpath data for all versions."
    val subTasks =
        sortedStonecutterVersions.reversed()
            .mapIndexed { index, version -> tasks.getByPath(":${version}:verifyReflection $version (${index + 1}-${sortedStonecutterVersions.size})") }
    var lastTask: Task? = null
    for (task in subTasks) {
        if (lastTask != null)
            task.dependsOn(lastTask)
        lastTask = task
    }
    dependsOn(subTasks)
    doLast {
        var allOk = true
        val failures = mutableListOf<String>()
        for ((index, task) in subTasks.withIndex()) {
            val version = sortedStonecutterVersions.reversed()[index]
            val ok = task.extra.get("ok") as Boolean
            if (!ok) {
                allOk = false
                failures.add("$version: ${task.extra.get("summary")}")
            }
        }
        println("\n========================================")
        if (allOk) {
            println("ALL VERSIONS PASSED VERIFICATION")
        } else {
            println("VERIFICATION FAILED for ${failures.size} version(s):")
            for (failure in failures) println("  $failure")
        }
        println("========================================")
    }
}