This page lists notes for JCEF releases.

**Contents**

- [Background](#background)
- [Development](#development)
- [Building from Source Code](#building-from-source-code)
  - [Building with Docker or GitHub Actions](#building-with-docker-or-github-actions)
  - [Building Manually](#building-manually)
    - [Downloading Source Code](#downloading-source-code)
    - [Building](#building)
    - [Packaging](#packaging)

---

# Background

The JCEF project is an extension of the Chromium Embedded Framework project hosted at <https://github.com/chromiumembedded/cef>. JCEF maintains a development branch that tracks the most recent CEF release branch. JCEF source code (both native code and Java code) can be built manually as described below.

# Development

Ongoing development of JCEF occurs on the [master branch](https://github.com/chromiumembedded/java-cef/tree/master). This location tracks the current CEF3 release branch.

# Building from Source Code

JCEF supports the following target architectures, using a matching Java runtime:

| Platform | Architectures |
| --- | --- |
| Windows | x86-64 and ARM64 |
| MacOS | x86-64 and ARM64 (Apple Silicon) |
| Linux | x86-64, ARM64 and 32-bit ARM |

32-bit Windows builds are also possible but untested. 32-bit Intel Linux builds
are unsupported. The manual build selects a matching CEF distribution from the
target architecture. Cross-compilation requires a target compiler/toolchain and
matching Java installation; setting `PROJECT_ARCH` alone does not provide them.

To build JCEF from source code you should begin by installing the build prerequisites for your operating system and development environment. For all platforms this includes:

* [CMake](http://cmake.org/download/) version 3.21 or newer.
* [Git](https://git-scm.com/book/en/v2/Getting-Started-Installing-Git).
* [Java Development Kit (JDK)](https://java.com/en/download/) version 7 to 25.
* [Python](https://www.python.org/downloads/) version 2.6+ or 3+.

For Linux platforms:

* Currently supported distributions include Debian 10 (Buster), Ubuntu 18 (Bionic Beaver), and related. Ubuntu 18.04 64-bit with GCC 7.5.0+ is recommended. Newer versions will likely also work but may not have been tested. Required packages include: build-essential, libgtk-3-dev.

For MacOS platforms:

* [Apache Ant](https://ant.apache.org/bindownload.cgi) is required to build the Java app bundle.
* Java versions newer than 8u121 through JDK 25 are supported.
* Xcode 16 to 27 building on MacOS 14.5 (Sonoma) or newer, using a macOS
  version supported by the selected Xcode release. See Apple's
  [Xcode system requirements](https://developer.apple.com/xcode/system-requirements/).
  The Xcode command-line tools must also be installed. The deployment target
  for built applications is MacOS 13.0 (Ventura).

JCEF enables Chromium's `MacOcclusionForceShutoff` feature by default on macOS,
merging it with the application's existing `enable-features` list. This disables
manual window occlusion detection on macOS 26 and newer to prevent deferred
occlusion updates from accessing destroyed Chromium state during shutdown.
Applications can opt out with `--disable-features=MacOcclusionForceShutoff` in
`CefAppHandler.onBeforeCommandLineProcessing`.

For Windows platforms:

* Visual Studio 2022 building on Windows 10 or newer. Windows 10/11 64-bit is recommended.

## Building with Docker or GitHub Actions

For a quick and easy build setup, you can run your builds on Docker
(Linux/Windows) or use GitHub Actions (with Docker). The [jcefbuild repository on
GitHub](https://github.com/jcefmaven/jcefbuild) can be forked and used to compile
your own custom sources, providing one-line build scripts for each platform,
Docker environments for Linux and Windows, as well as GitHub Actions workflows
for all platforms. For architecture-specific setup, including Windows ARM64 and
Linux ARM builds, visit that repository's README.

## Building Manually

Building can also be performed as a series of manual steps.

### Downloading Source Code

Download JCEF source code using Git.

```sh
# The JCEF source code will exist at `/path/to/java-cef/src`
cd /path/to/java-cef
git clone https://github.com/chromiumembedded/java-cef.git src
```

### Building

1\. Run CMake to generate platform-specific project files and then build the resulting native targets. See CMake output for any additional steps that may be necessary. For example, to generate a Release build of the `jcef` and `jcef_helper` targets:

Choose one generator and platform configuration below for each build directory.

```sh
# Enter the JCEF source code directory.
cd /path/to/java-cef/src

# Create and enter the `jcef_build` directory.
# The `jcef_build` directory name is required by other JCEF tooling
# and should not be changed.
mkdir jcef_build && cd jcef_build

# Linux: Generate 64-bit Unix Makefiles.
cmake -G "Unix Makefiles" -DCMAKE_BUILD_TYPE=Release ..
# Build using Make.
make -j4

# Linux: Alternatively, generate and build with Ninja.
cmake -G "Ninja" -DCMAKE_BUILD_TYPE=Release ..
ninja

# MacOS: Generate 64-bit Xcode project files.
cmake -G "Xcode" -DPROJECT_ARCH="x86_64" ..
# Open jcef.xcodeproj in Xcode
# - Select Scheme > Edit Scheme and change the "Build Configuration" to "Release"
# - Select Product > Build.

# MacOS: Generate ARM64 Xcode project files.
cmake -G "Xcode" -DPROJECT_ARCH="arm64" ..
# Open jcef.xcodeproj in Xcode
# - Select Scheme > Edit Scheme and change the "Build Configuration" to "Release"
# - Select Product > Build.

# MacOS: Alternatively, generate and build ARM64 with Ninja.
# Use PROJECT_ARCH="x86_64" for an Intel build.
cmake -G "Ninja" -DPROJECT_ARCH="arm64" -DCMAKE_BUILD_TYPE=Release ..
ninja

# Windows: Generate 64-bit VS2022 project files.
cmake -G "Visual Studio 17 2022" -A x64 ..
cmake --build . --config Release
# Alternatively, open jcef.sln in Visual Studio
# - Select Build > Configuration Manager and change the "Active solution configuration" to "Release"
# - Select Build > Build Solution.

# Windows: Generate and build ARM64 VS2022 project files.
cmake -G "Visual Studio 17 2022" -A ARM64 ..
cmake --build . --config Release
```

JCEF supports a number of different project formats via CMake including [Ninja](http://martine.github.io/ninja/). See comments in the top-level [CMakeLists.txt](https://github.com/chromiumembedded/java-cef/blob/master/CMakeLists.txt) file for additional CMake usage instructions.

On native Linux ARM64 and ARM systems, CMake selects `linuxarm64` and `linuxarm`
respectively. `-DPROJECT_ARCH=arm64` or `arm` can select the CEF architecture
explicitly when using a matching toolchain. MacOS uses `arm64` or `x86_64`;
Windows uses the compiler architecture selected by Visual Studio's `-A` option
or the Ninja developer environment.

Use the corresponding platform argument for Java compilation, launch, tests and
packaging:

| Target | Tool platform | JOGL/GlueGen native suffix |
| --- | --- | --- |
| Linux x86-64 | `linux64` | `linux-amd64` |
| Linux ARM64 | `linuxarm64` | `linux-aarch64` |
| Linux ARM | `linuxarm` | `linux-armv6hf` |
| Windows x86 | `win32` | `windows-i586` |
| Windows x86-64 | `win64` | `windows-amd64` |
| Windows ARM64 | `winarm64` | `windows-aarch64` |
| MacOS x86-64 or ARM64 | `macosx64` | `macosx-universal` |

The checkout supplies Intel Linux/Windows native JARs and universal macOS JARs.
Other targets require matching `gluegen-rt-natives-<suffix>.jar` and
`jogl-all-natives-<suffix>.jar` under `third_party/jogamp/jar/`, built for the
same JOGL/GlueGen version as the Java libraries. Packaging checks these inputs
before assembling a distribution; it never substitutes Intel natives for ARM.
Architecture selection does not establish native build or runtime validation on
that platform; record results using the [testing guide](testing.md).

On macOS, targets and bundled components use ad-hoc signing by default. To use
an installed signing identity, pass
`-DCMAKE_XCODE_ATTRIBUTE_CODE_SIGN_IDENTITY="Your signing identity"` when
configuring. The build signs nested components before signing the app bundle.

2\. On Windows and Linux build the JCEF Java classes using the _compile.[bat\|sh]_ tool.

```sh
cd /path/to/java-cef/src/tools
compile.bat win64
```

On MacOS the JCEF Java classes are already built by the CMake project.

3\. On Windows and Linux test that the resulting build works using the _run.[bat\|sh]_ tool. You can either run the simple example (see java/simple/MainFrame.java) or the detailed one (see java/detailed/MainFrame.java) by appending "detailed" or "simple" to the _run.[bat\|sh]_ tool. This example assumes that the "Release" configuration was built in step 1 and that you want to use the detailed example.

```sh
cd /path/to/java-cef/src/tools
run.bat win64 Release detailed
```

On MacOS run jcef\_app for the detailed example. Either use the command-line or double-click on jcef\_app in Finder.

```sh
cd /path/to/java-cef/src/jcef_build/native/Release
open jcef_app.app
```

See the [testing guide](testing.md) for validation guidance and troubleshooting.

### Packaging

After building the Release configurations you can use the _make\_distrib.[bat\|sh]_ script to create a binary distribution.

```sh
cd /path/to/java-cef/src/tools
make_distrib.bat win64
```

If the process succeeds a binary distribution package will be created in the /path/to/java-cef/src/binary\_distrib directory. See the README.txt file in that directory for usage instructions.
