/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.cli.test.utils

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.amper.frontend.schema.DefaultVersions
import org.jetbrains.amper.processes.output.ProcessOutputMode
import org.jetbrains.amper.processes.runProcess
import org.jetbrains.amper.test.Dirs
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream
import javax.tools.ToolProvider
import kotlin.io.path.createDirectories
import kotlin.io.path.createParentDirectories
import kotlin.io.path.div
import kotlin.io.path.exists
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.outputStream
import kotlin.io.path.pathString
import kotlin.io.path.readBytes
import kotlin.io.path.readLines
import kotlin.io.path.relativeTo
import kotlin.io.path.walk
import kotlin.io.path.writeText
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.seconds

/**
 * A fake Kotlin repository, and a fake Kotlin/Native distribution built from it.
 *
 * It replaces the real SDK builder of the Kotlin repository, which requires a multi-gigabyte toolchain.
 */
internal class FakeKotlinNative private constructor(private val rootDir: Path) {

    private val repository = rootDir / "kotlin"
    private val konanHome = rootDir / "kotlin-native-dist"
    private val buildsLog = rootDir / "builds.txt"
    private val compilationsLog = rootDir / "compilations.txt"
    private val compilerRunsDir = rootDir / "compiler-runs"
    private val testRunsLog = rootDir / "test-runs.txt"
    private val testReport = rootDir / "test-report.xml"

    /**
     * The number of times the SDK builder was run.
     */
    val buildsCount: Int
        get() = if (buildsLog.exists()) buildsLog.readLines().size else 0

    fun configureEnvironment(environment: MutableMap<String, String>) {
        environment["KOTLIN_TOOLCHAIN_NATIVE_SDK_KOTLIN_REPOSITORY"] = repository.pathString
        environment["KOTLIN_TOOLCHAIN_NATIVE_SDK_KONAN_HOME"] = konanHome.pathString
    }

    /**
     * The number of times the compiler was run.
     */
    val compilationsCount: Int
        get() = if (compilationsLog.exists()) compilationsLog.readLines().size else 0

    /**
     * The arguments of each compilation of a module, in the order of their execution.
     */
    val compilerRuns: List<List<String>>
        get() = toolRuns("konanc")

    /**
     * The arguments of each generation of C bindings for a module, in the order of their execution.
     */
    val cinteropRuns: List<List<String>>
        get() = toolRuns("cinterop")

    private fun toolRuns(tool: String): List<List<String>> =
        (if (compilerRunsDir.exists()) compilerRunsDir.listDirectoryEntries() else [])
            .sortedBy { it.name }
            .map { it.readLines() }
            .filter { it.first() == tool }
            .map { it.drop(1) }

    /**
     * The arguments of the Gradle builds that ran the compiler tests.
     */
    val testRuns: List<String>
        get() = if (testRunsLog.exists()) testRunsLog.readLines() else []

    /**
     * Sets the results of the compiler tests to the given `testcase` elements of a JUnit XML report.
     */
    fun setTestCases(testCases: String) {
        testReport.writeText("<testsuite name=\"BoxTest\">$testCases</testsuite>")
    }

    fun setCompilerRevision(commitHash: String, isClean: Boolean = true) {
        (konanHome / "konan/compiler.revision").writeText("clean=$isClean\nrevision=$commitHash\n")
    }

    fun setCompilerVersion(version: String) {
        (konanHome / "konan/konan.properties").writeText("compilerVersion=$version\n")
    }

    private fun createDistribution() {
        (konanHome / "konan").createDirectories()
        setCompilerVersion(DefaultVersions.kotlin)
        val compiler = (konanHome / "bin").createDirectories() / "konanc"
        compiler.writeText("""
            #!/bin/sh
            echo "${'$'}@" >> '$compilationsLog'
        """.trimIndent() + "\n")
        check(compiler.toFile().setExecutable(true))
        createCompilerJar()
    }

    /**
     * Creates the compiler that is used to build modules, which is run without the scripts from the distribution.
     */
    private fun createCompilerJar() {
        val classesDir = (rootDir / "compiler-classes").createDirectories()
        val source = (rootDir / "compiler-sources").createDirectories() / "MainKt.java"
        source.writeText(fakeCompilerSource)
        val exitCode = ToolProvider.getSystemJavaCompiler()
            .run(null, null, null, "-d", classesDir.pathString, source.pathString)
        assertEquals(0, exitCode, "Failed to compile the fake compiler")

        val jar = (konanHome / "konan/lib").createDirectories() / "kotlin-native-compiler-embeddable.jar"
        JarOutputStream(jar.outputStream()).use { output ->
            classesDir.walk().forEach { classFile ->
                output.putNextEntry(JarEntry(classFile.relativeTo(classesDir).invariantSeparatorsPathString))
                output.write(classFile.readBytes())
                output.closeEntry()
            }
        }
    }

    private val fakeCompilerSource = """
        package org.jetbrains.kotlin.cli.utilities;

        import java.nio.file.*;
        import java.util.*;
        import java.util.regex.*;

        public class MainKt {
            public static void main(String[] args) throws Exception {
                List<String> arguments = new ArrayList<>();
                for (String argument : args) {
                    if (argument.startsWith("@")) {
                        Matcher matcher = Pattern.compile("'([^']*)'|(\\S+)").matcher(Files.readString(Path.of(argument.substring(1))));
                        while (matcher.find()) arguments.add(matcher.group(1) != null ? matcher.group(1) : matcher.group(2));
                    } else {
                        arguments.add(argument);
                    }
                }
                Path log = Files.createDirectories(Path.of("$compilerRunsDir"));
                Files.write(log.resolve(System.currentTimeMillis() + "-" + ProcessHandle.current().pid() + ".txt"), arguments);

                if (arguments.contains("-produce=program")) {
                    Path program = Path.of(option(arguments, "-output=") + ".kexe");
                    String output = arguments.contains("-generate-test-runner")
                            ? "##teamcity[testStarted name='fake test']\n##teamcity[testFinished name='fake test']"
                            : "Program with arguments: ${'$'}*";
                    Files.writeString(program, "#!/bin/sh\necho \"" + output + "\"\n");
                    program.toFile().setExecutable(true);
                } else if (arguments.contains("-o")) {
                    Files.writeString(Path.of(arguments.get(arguments.indexOf("-o") + 1)), "bindings");
                } else {
                    Files.writeString(Path.of(option(arguments, "-output=")), "library");
                }
            }

            private static String option(List<String> arguments, String prefix) {
                return arguments.stream().filter(it -> it.startsWith(prefix)).findFirst().get().substring(prefix.length());
            }
        }
    """.trimIndent()

    /**
     * The revision of the [repository] that the distribution is built from.
     */
    lateinit var revision: String
        private set

    private suspend fun createRepository(): String {
        repository.createDirectories()
        (repository / ".gitignore").writeText("local.properties\nbuild\n")
        writeRuntime("main/cpp/Console.cpp", "original console")
        writeRuntime("main/cpp/Types.h", "original types")
        writeRuntime("porting/cpp/Clock.cpp", "original clock")
        writeRuntime("porting/cpp/ThreadId.cpp", "original thread id")
        val gradleWrapper = repository / "gradlew"
        gradleWrapper.writeText("""
            #!/bin/sh
            set -e
            for argument in "${'$'}@"; do
              case "${'$'}argument" in
                -PcustomSdk.description=*) description="${'$'}{argument#*=}" ;;
                -PcustomSdk.output=*) sdk="${'$'}{argument#*=}" ;;
                -PcustomSdk.testSuite=*) suite="${'$'}{argument#*=}" ;;
                -PcustomSdk.target=*) target="${'$'}{argument#*=}" ;;
              esac
            done
            if [ "${'$'}target" = linux_x64 ]; then
              echo '{'
              echo '  "targetTriple": "x86_64-unknown-linux-gnu",'
              echo '  "clangFlags": "-cc1 -emit-obj -disable-llvm-optzns -x ir -ffunction-sections -fdata-sections -femulated-tls -mrelocation-model pic -target-abi aapcs"'
              echo '}'
              exit 0
            elif [ -n "${'$'}target" ]; then
              echo "Unknown target: ${'$'}target" >&2
              exit 1
            fi
            if [ -n "${'$'}suite" ]; then
              echo "${'$'}@" >> '$testRunsLog'
              results="kotlin-native/build/test-results/customSdkTest/${'$'}suite/DEBUG"
              mkdir -p "${'$'}results"
              cp '$testReport' "${'$'}results/TEST-BoxTest.xml"
              if grep -q '<failure' '$testReport'; then
                echo "There were failing tests" >&2
                exit 1
              fi
              exit 0
            fi
            echo "${'$'}@" >> '$buildsLog'
            id=${'$'}(sed -n 's/.*"id": "\(.*\)".*/\1/p' "${'$'}description")
            if [ "${'$'}id" = broken ]; then
              echo "The target is not supported" >&2
              exit 1
            fi
            mkdir -p "${'$'}sdk/runtime"
            find kotlin-native/runtime/src/main -name '*.cpp' | sort | xargs cat > "${'$'}sdk/runtime/runtime.bc"
            echo interface > "${'$'}sdk/runtime/compiler_interface.bc"
            sources=${'$'}(dirname "${'$'}description")
            for service in kotlin-native/runtime/src/porting/cpp/*.cpp; do
              replacement="${'$'}sources/port/${'$'}(basename "${'$'}service")"
              if [ -f "${'$'}replacement" ]; then service="${'$'}replacement"; fi
              cat "${'$'}service" >> "${'$'}sdk/runtime/porting.bc"
            done
            if [ -d "${'$'}sources/files" ]; then
              cp -RP "${'$'}sources/files" "${'$'}sdk/files"
            fi
            if grep -q clean=true '$konanHome/konan/compiler.revision' && git diff --quiet HEAD -- '*.h'; then
              mode=release
            else
              mode=local
            fi
            triple=${'$'}(sed -n 's/.*"targetTriple": "\(.*\)".*/\1/p' "${'$'}description")
            printf 'formatVersion=1\nid=%s\nmode=%s\nkonan.targetTriple=%s\n' "${'$'}id" "${'$'}mode" "${'$'}triple" > "${'$'}sdk/manifest.properties"
            abi_version=${'$'}(sed -n 's/.*"abiVersion": \([0-9]*\).*/\1/p' "${'$'}description")
            echo "abiVersion=${'$'}{abi_version:-1}" >> "${'$'}sdk/manifest.properties"
            fingerprint=${'$'}(find "${'$'}sources/files/include" -type f -exec cat {} + 2>/dev/null | cksum | cut -d ' ' -f 1)
            echo "interfaceFingerprint=${'$'}fingerprint" >> "${'$'}sdk/manifest.properties"
            if [ -d "${'$'}sources/files/tools" ]; then
              echo host=linux_x64 >> "${'$'}sdk/manifest.properties"
            fi
        """.trimIndent() + "\n")
        check(gradleWrapper.toFile().setExecutable(true))

        git("init", "--quiet")
        return commit()
    }

    /**
     * Changes the runtime in the Kotlin repository, and makes the distribution look like it's built from this change.
     */
    suspend fun updateRuntime(path: String, text: String) {
        writeRuntime(path, text)
        revision = commit()
        setCompilerRevision(revision)
    }

    private fun writeRuntime(path: String, text: String) {
        (repository / "kotlin-native/runtime/src" / path).createParentDirectories().writeText("$text\n")
    }

    private suspend fun commit(): String {
        git("add", "--all")
        git("-c", "user.name=Test", "-c", "user.email=test@example.com", "commit", "--quiet", "--no-gpg-sign", "--message=Test")
        return git("rev-parse", "HEAD")
    }

    private suspend fun git(vararg args: String): String {
        val result = runProcess(repository, command = ["git"] + args, outputMode = ProcessOutputMode.capture())
        assertEquals(0, result.exitCode.value, "git ${args.joinToString(" ")} failed:\n${result.stderr}")
        return result.stdout.trim()
    }

    companion object {
        suspend fun createIn(rootDir: Path): FakeKotlinNative {
            val kotlinNative = FakeKotlinNative(rootDir)
            kotlinNative.revision = kotlinNative.createRepository()
            kotlinNative.createDistribution()
            kotlinNative.setCompilerRevision(kotlinNative.revision)
            kotlinNative.setTestCases("""<testcase name="testOk()"/>""")
            return kotlinNative
        }
    }
}

internal const val WAITING_FOR_SDK_MESSAGE = "Waiting for another build or test run of a Kotlin/Native SDK to finish"

/**
 * Runs the given [block] while the Kotlin sources of the given distribution look like they are used by another build.
 *
 * The [block] can release the lock. It's released automatically after some time, so that the test doesn't hang.
 */
internal suspend fun <T> withLockedKotlinSources(kotlinNative: FakeKotlinNative, block: suspend (FileLock) -> T): T {
    val lockDir = (Dirs.userCacheRoot / "kotlin-native-sdk").createDirectories()
    val lockFile = lockDir / "kotlin-${kotlinNative.revision}.lock"
    return FileChannel.open(lockFile, StandardOpenOption.CREATE, StandardOpenOption.WRITE).use { channel ->
        val lock = channel.lock()
        withContext(Dispatchers.Default) { // the delay must not be skipped by the test dispatcher
            val timeout = launch {
                delay(30.seconds)
                lock.release()
            }
            block(lock).also { timeout.cancel() }
        }
    }
}
