---
description: Learn how to use the `native/sdk` product type in a module to build a custom Kotlin/Native SDK for a new target.
---
# :fontawesome-solid-microchip: Kotlin/Native SDK

Use the `native/sdk` product type in a module to build a custom Kotlin/Native SDK.
Such an SDK adds a target that is not built into the Kotlin/Native compiler: it describes the target, and contains
the Kotlin/Native runtime compiled for this target along with its platform libraries.

!!! warning "Experimental"

    Custom SDKs are an experimental feature of Kotlin/Native, and their format can change in any Kotlin version.
    An SDK only works with the Kotlin version it was built for.

    SDKs can only be built on Linux x64 at the moment.

To create a project with a small working SDK, run:

```shell
kotlin init --from-template=native-sdk
```

The project contains everything you usually need to change: the description of the target, the platform libraries, the
services of the Kotlin/Native runtime, and an extension of the compiler. Run `kotlin build` to build the SDK from them.

## Module layout

Here is an overview of the module layout for a Kotlin/Native SDK:

```shell
my-sdk/
├─ defs/ #(1)!
│  ├─ device.def
│  ╰─ posix.def
├─ extensions/ #(2)!
│  ╰─ DevicePort.kt
├─ files/ #(3)!
│  ╰─ include/
│     ╰─ device.h
├─ port/ #(4)!
│  ╰─ Clock.cpp
├─ providers/ #(5)!
│  ╰─ deviceInfo/
│     ╰─ DeviceInfo.kt
├─ runtime/ #(6)!
│  ├─ main/
│  ╰─ ...
├─ tests/ #(7)!
│  ╰─ run.sh
├─ module.yaml
╰─ target.json #(8)!
```

1. Optional [definition files](https://kotlinlang.org/docs/native-definition-file.html) of the platform libraries.
   Programs can only use the libraries that are defined here. For example, there is no `platform.posix` without
   `posix.def`.
2. Optional [extension of the compiler](#extending-the-compiler).
3. Optional files that are copied to the SDK as is, such as a system root in `files/sysroot`. The headers in
   `files/include` are visible to the definition files.
4. Optional [replacements for the services of the runtime](#replacing-the-services-of-the-runtime), such as the clock
   or the console.
5. Optional Kotlin libraries that can use the platform libraries. Each subdirectory is compiled as a separate
   library, and its name must be different from the names of the definition files.
6. Optional [sources of the Kotlin/Native runtime](#changing-the-runtime).
7. Optional files for [compiler tests](#testing-your-sdk). They are not a part of the SDK.
8. The description of the target.

The product type doesn't support `platforms`, because the SDK describes its own target in `target.json`:

```json title="target.json"
{
  "id": "my-native-sdk",
  "targetTriple": "aarch64-unknown-linux-gnu"
}
```

The `id` is the name of your target, so make sure to change it if you start from the template. It can't be the name of a
target that Kotlin/Native already supports.
The architecture, the format of object files, and the default compiler flags follow from the `targetTriple`.
These two properties are required. Most of the other ones have the same names and meaning as in the `konan.properties`
file of the Kotlin/Native compiler.

By default, the headers and libraries of the target system are taken from `files/sysroot`, and programs are not linked
with any system libraries or startup files. Use properties like `linkerKonanFlags` and `crtFilesLocation`, or
[an extension](#extending-the-compiler), to add them.

The values can refer to:

* the files of the SDK: `@SDK@` is its root directory
* the properties of built-in targets. For example, `$targetSysRoot.linux_x64` is the system root that Kotlin/Native
  downloads for Linux x64.

The template uses the second option, so you can build it and run programs on Linux x64 without any changes:

```json title="target.json"
{
  "id": "my-native-sdk",
  "targetTriple": "x86_64-custom-linux-gnu",
  "dependencies": "$toolchainDependency.linux_x64",
  "gccToolchain": "$gccToolchain.linux_x64",
  "targetSysRoot": "$targetSysRoot.linux_x64",
  "libGcc": "$libGcc.linux_x64",
  "dynamicLinker": "$dynamicLinker.linux_x64",
  "abiSpecificLibraries": "$abiSpecificLibraries.linux_x64",
  "crtFilesLocation": "$crtFilesLocation.linux_x64",
  "linkerKonanFlags": "$linkerKonanFlags.linux_x64"
}
```

The toolchain and the system root are downloaded because they are listed in `dependencies`. Replace these properties when
you have the files for your own target.

If your target is similar to one that Kotlin/Native already supports, print the description of that target, and take the
properties you need from it:

```shell
kotlin tool native-sdk-target linux_arm64
```

The other properties are described in the documentation of custom SDKs in the Kotlin repository
(`kotlin-native/custom-sdk/README.md`).

## Building your SDK

Run `kotlin build` to build the SDK. The path to the resulting `<id>.knsdk` directory is printed at the end of the build.

The runtime is compiled from the sources of Kotlin, so [Git](https://git-scm.com/) must be installed on your machine.
The first build for a given Kotlin version downloads these sources and the native toolchain. It takes a while and
requires several gigabytes of disk space.

The Kotlin version comes from the module settings, like in any other module. It must support custom SDKs:

```yaml title="module.yaml"
product: native/sdk

settings:
  kotlin:
    version: <version>
```

## Using your SDK

To write a program for your target, add a module with the `native/app` product type to the project, and specify the
SDK in `settings.native.sdk`. It can be a module of the same project:

```yaml title="app/module.yaml"
product: native/app

settings:
  native:
    sdk: //my-sdk
```

If the SDK is [published](#publishing-your-sdk), specify its Maven coordinates instead:

```yaml title="app/module.yaml"
product: native/app

repositories:
  - https://repo.example.com/releases

settings:
  native:
    sdk: com.example:my-native-sdk:1.0
```

Don't add the Kotlin version to the version of the SDK: the publication for the Kotlin version of your module is found
automatically. The SDK is downloaded once, and shared by all projects on your machine.

`kotlin build` builds or downloads the SDK first, and then builds the program. See [Kotlin/Native application](native-app.md) for the layout
of the module and the entry point. The `platform.*` packages only contain the libraries that are defined in the SDK.

Each application is built with one SDK. If you have several SDKs, add an application for each of them, and move the
common code to a [library](#sharing-code-between-sdks).

The SDK and the modules that use it must have the same Kotlin version, even if they are in the same project.

!!! note "Libraries from Maven repositories"

    Dependencies of the application must support the `customSdk` platform. Libraries that are only published for other
    platforms can't be used, even if they support all built-in targets of Kotlin/Native.

### Running programs

`kotlin run` runs the program on your machine, and `kotlin test` does the same with the tests of the application.
If the SDK is meant for another architecture or operating system, provide an executable file that runs programs in an
emulator or on a device. It's the same file that runs [the tests of the compiler](#testing-your-sdk):

```yaml title="my-sdk/module.yaml"
product: native/sdk

settings:
  nativeSdk:
    tests:
      executor: tests/run.sh
```

This file is not a part of the published SDK, because it usually depends on the programs that are installed on your
machine. If you use an SDK from a Maven repository, or need to run one of the applications in a different way, specify
the file in the module of the application:

```yaml title="app/module.yaml"
product: native/app

settings:
  native:
    sdk: com.example:my-native-sdk:1.0
    executor: run.sh
```

### Sharing code between SDKs

A [Kotlin Multiplatform library](kmp-lib.md) can support custom SDKs along with other platforms. All SDKs correspond to
the same `customSdk` platform:

```yaml title="shared/module.yaml"
product:
  type: kmp/lib
  platforms: [jvm, linuxX64, customSdk]
```

Such a library is compiled once, and works with any SDK. That's why it can only use Kotlin libraries, but not the
`platform.*` packages or C libraries. Its tests are not run for the `customSdk` platform, because they need a specific
SDK.

The library can still call functions that depend on the target. Declare such a function without a body, and implement it
in each SDK, in one of the libraries from the `providers` directory, or in the application:

```kotlin title="shared/src@customSdk/contract.kt"
@file:OptIn(ExperimentalNativeApi::class)

package contract

import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.DefinedInSdk

@DefinedInSdk
external fun deviceName(): String
```

```kotlin title="my-sdk/providers/deviceInfo/DeviceInfo.kt"
@file:OptIn(ExperimentalNativeApi::class)

package deviceinfo

import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.ProvidesSdkFunction

@ProvidesSdkFunction("contract.deviceName")
fun deviceName(): String = "My device"
```

The compiler checks that the implementation exists when it links a program.

If the library needs the platform libraries of your SDK, specify this SDK in the module of the library as well:

```yaml title="device-lib/module.yaml"
product:
  type: kmp/lib
  platforms: [customSdk]

settings:
  native:
    sdk: //my-sdk
```

Such a library only works with this SDK, and can't be published yet.

## Replacing the services of the runtime

The Kotlin/Native runtime uses a few services of the operating system, such as the clock, the console, or the memory
mappings. The `port` directory contains their implementations, one file per service. If your target needs another
implementation of a service, change its file, such as `port/Clock.cpp`, and run `kotlin build`.

The services that are not in the `port` directory are taken from Kotlin, so you can delete the ones you're not going to
change. To add a service to your project, run:

```shell
kotlin tool native-sdk-port Clock
```

Run the command without arguments to see the available services, or with `--all` to add all of them.

The functions that a service must implement are declared in the header that is included at the beginning of the file.
Any changes in the `port` directory are allowed, so such an SDK can always be published.

When you change the Kotlin version of your module, run `kotlin tool native-sdk-port` to get the changes that were made
in the default implementations. If they contradict your changes, the command lists these files and leaves them as is.
The `kotlin-revision.txt` file in the `port` directory is necessary for these updates, so keep it in your version
control system.

## Changing the runtime

If it's not enough to [replace separate services](#replacing-the-services-of-the-runtime), you can change any part of
the runtime. Copy its sources to your project:

```shell
kotlin tool native-sdk-runtime
```

The `runtime` directory now contains the C and C++ sources of the Kotlin/Native runtime: the memory manager, the garbage
collector, the threads, and so on. Change them right there, or add new files, and run `kotlin build`.

The layout is the same as in the `kotlin-native/runtime/src` directory of the Kotlin repository. The files that are
missing in your project are taken from there, so you can delete the ones you're not going to change, or the whole
`runtime` directory.

!!! warning "Changes in headers"

    The compiler depends on the headers of the runtime and on the `compiler_interface` directory. If you change them,
    your SDK only works with the very same build of the compiler, and can only be published to Maven local.
    The changes in other C and C++ files don't have this limitation.

The Kotlin sources of the standard library can't be changed, because it's shared by all targets.

### Updating Kotlin

The runtime has to correspond to the Kotlin version of your module. When you change this version, run:

```shell
kotlin tool native-sdk-runtime
```

This command updates the runtime in your project, and keeps your changes. If they contradict the changes in Kotlin, the
command lists the files that you need to fix. The conflicts are marked in the same way as in Git.

If your project also has the `port` directory, run `kotlin tool native-sdk-port` as well: the services have to match the
rest of the runtime.

The `kotlin-revision.txt` file in the `runtime` directory is necessary for these updates, so keep it in your version
control system.

## Extending the compiler

An extension is a Kotlin class that changes how the compiler builds programs for your target. For example, it can use
another linker or other calling conventions. Put its sources in the `extensions` directory, and specify the name of the
class in `target.json`:

```json title="target.json"
{
  "id": "my-native-sdk",
  "targetTriple": "aarch64-unknown-linux-gnu",
  "compilerExtension": "port.DevicePort"
}
```

```kotlin title="extensions/DevicePort.kt"
package port

import org.jetbrains.kotlin.konan.exec.Command
import org.jetbrains.kotlin.konan.target.*

class DevicePort : NativeSdkExtension() {

    override fun createLinker(sdk: NativeCustomSdk, platform: Platform): LinkerFlags = DeviceLinker(platform.linker)
}

// Adds an option to the commands of the default linker
private class DeviceLinker(private val default: LinkerFlags) : LinkerFlags(default.configurables) {

    override fun filterStaticLibraries(binaries: List<String>) = default.filterStaticLibraries(binaries)

    override fun LinkerArguments.finalLinkCommands(): List<Command> {
        val commands = with(default) { finalLinkCommands() }
        if (kind == LinkerOutputKind.STATIC_LIBRARY) return commands // the linker is not used for static libraries
        return commands.onEach { it.apply { +"-Map=$executable.map" } }
    }
}
```

Override `createTargetAbi` to change the calling conventions. The extension is compiled when you build the SDK, and
becomes a part of it.

You don't need an extension to choose the processor. Use the `targetCpu` and `targetCpuFeatures` properties in
`target.json` instead.

## Checking your SDK

Run `kotlin check native-sdk` to make sure that your SDK is ready to be used on other machines.
This check is also a part of `kotlin check`. It fails if:

* the SDK refers to absolute paths on your machine, such as the path to a linker outside `files`
* the SDK contains symbolic links that lead outside it
* the compiler can't link a small program and a static library with a copy of the SDK in another directory

The check only warns you if:

* the names of some files only differ in case. Such an SDK works on Linux, but it can't be correctly unpacked on macOS
  and Windows with their default settings.
* the SDK only works with the compiler it was built with (see
  [Using a custom Kotlin/Native compiler](#using-a-custom-kotlinnative-compiler))

The linked program is not run, because it's meant for the target of the SDK.

## Testing your SDK

Run `kotlin test` to run the tests of the Kotlin/Native compiler with your SDK. By default, only a few smoke tests are
run. They check the features that depend on the target the most. Use the `--sdk-suite` option to select other tests:

| Suite    | Description                                                    |
|----------|----------------------------------------------------------------|
| `smoke`  | The basic features that depend on the target (default)         |
| `stdlib` | The tests of the standard library                              |
| `box`    | The tests of the code generated by the compiler                |
| `full`   | All available tests. It takes a very long time to run them all |

The tests are compiled on your machine, but they usually can't run there. That's why you need to provide an executable
file that runs them, for example in an emulator or on a device:

```yaml title="module.yaml"
product: native/sdk

settings:
  nativeSdk:
    tests:
      executor: tests/run.sh
```

This file gets the path to the compiled test as the first argument, followed by the arguments of this test. It must
pass the standard streams and the exit code through:

```shell title="tests/run.sh"
#!/bin/sh
exec qemu-aarch64 -L /path/to/sysroot "$@"
```

Without the `executor`, the tests are only compiled. The same file runs [the programs](#running-programs) that are built
with the SDK.

The first run compiles the tests, so it takes several minutes and requires a few more gigabytes of disk space.
The JUnit XML reports are placed in the `build/reports/<module>/native-sdk/<suite>` directory.
The smoke tests are also a part of `kotlin check`.

### Known failures

If some tests are known to fail with your SDK, list them in a file to only see the new failures:

```yaml title="module.yaml"
settings:
  nativeSdk:
    tests:
      executor: tests/run.sh
      expectedFailures: tests/expected-failures.tsv
```

Each line of this file describes one test in one mode, and consists of four fields separated by tabs:

1. The name of the class and the test: `<class>#<method>`, without parentheses. Nested classes are separated with `$`.
2. The compilation mode: `DEBUG`, `OPT`, or `NO`.
3. `FAIL` to run the test and expect a failure, or `SKIP` to not run the test at all.
4. The reason.

Lines that start with `#` are ignored. The tests from this file are reported as skipped. If a test that is expected to
`FAIL` passes, it's reported as a failure, so you know that it can be removed from the file.

## Publishing your SDK

SDKs are published to Maven repositories in the same way as [libraries](../publishing/libraries.md):

```yaml title="module.yaml"
product: native/sdk

repositories:
  - id: my-repository
    url: https://repo.example.com/releases
    publish: true

settings:
  publishing:
    enabled: true
    group: com.example
    artifactId: my-native-sdk
    version: 1.0
```

Then run `kotlin publish my-repository`.

The Kotlin version is added to the version of the publication, because the SDK only works with this Kotlin version.
For example, the SDK above is published as `com.example:my-native-sdk:1.0-2.5.20` if it's built for Kotlin 2.5.20.
This way, you can publish the same SDK for several Kotlin versions.

The publication consists of the following files:

| File extension     | Description                                                                                             |
|--------------------|---------------------------------------------------------------------------------------------------------|
| `knsdk.tar.gz`     | The archive with the `<id>.knsdk` directory                                                             |
| `knsdk.properties` | The properties from the manifest of the SDK, and the SHA-256 checksum of the archive (`archive.sha256`) |

If the SDK contains tools that only run on a specific host, the name of this host is used as the classifier.

The SDK must pass the `native-sdk` check to be published, unless you publish it to Maven local.

### Updating a published SDK

Libraries that use the platform libraries of an SDK are compiled for its `id` and its ABI version. They work with all
SDKs that have the same `id` and ABI version, so you can fix the services of the runtime or the linker without breaking
them.

If a new version of your SDK is not compatible with these libraries, increase its ABI version in `target.json`:

```json title="target.json"
{
  "id": "my-native-sdk",
  "abiVersion": 2,
  "targetTriple": "aarch64-unknown-linux-gnu"
}
```

It's necessary if you remove or change declarations in the C headers, in `defs`, or in `providers`, or if you replace
the C library. The compiler can't detect such changes itself. The default ABI version is 1.

The `native-sdk` check compares your SDK with its last release in the repositories that you publish it to, except for
Maven local. It shows a warning if the C headers, `defs`, `providers`, or the C compiler flags have changed, but the ABI
version is the same. Ignore this warning if the change is compatible, for example if you only added a function.

## Using a custom Kotlin/Native compiler

If you work on Kotlin itself, you can build an SDK for a compiler that isn't published anywhere.
Use the following environment variables:

| Environment variable                           | Description                                                                                                                                            |
|------------------------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------|
| `KOTLIN_TOOLCHAIN_NATIVE_SDK_KONAN_HOME`       | The path to the Kotlin/Native distribution to use, for example `kotlin-native/dist` in your checkout of the Kotlin repository.                          |
| `KOTLIN_TOOLCHAIN_NATIVE_SDK_KOTLIN_REPOSITORY` | The URL or the path of the Git repository that contains the commit that this distribution was built from. The default is the Kotlin repository on GitHub. |

If this distribution was built from sources with local changes, the SDK only works with this very distribution.
You can publish such an SDK to Maven local, but not to other repositories.
