# Repository guidance

Read [CONTRIBUTING.md](CONTRIBUTING.md) and [AI_POLICY.md](AI_POLICY.md) before
changing code or documentation. CONTRIBUTING.md owns coding standards, public
interface approval and JNI regeneration. Follow the [testing guide](docs/testing.md)
for test selection and validation requirements.
Use [plan guidance](docs/plan-guidance.md) for execution plans and
[review guidance](docs/review-guidance.md) for reviews.

Preserve unrelated working-tree changes and stage explicit paths.

## Build orientation

Run CMake configuration and build commands outside managed sandboxes.

Follow [branches and building](docs/branches_and_building.md) for setup, build,
launch and packaging commands. Use `jcef_build/` at the checkout root: the run
and distribution scripts hard-code this directory name.

- `CEF_VERSION` in [CMakeLists.txt](CMakeLists.txt) selects the CEF binary
  distribution downloaded into `third_party/cef/` during configuration.
- Configuration also generates `native/jcef_version.h` and downloads
  clang-format into `tools/buildtools/`.
- On macOS, CMake invokes Ant using [build.xml](build.xml). Classes, jars and
  `jcef_app.app` are written under `jcef_build/native/<config>/`. The bundle
  includes the CEF framework and Helper apps. Preserve its JVM options from
  `build.xml` when constructing a separate modern-JDK launch.
- On Linux and Windows, compile Java separately with `tools/compile.{sh,bat}`;
  classes go under `out/<platform>/`. Native outputs are under
  `jcef_build/native/<config>/`.
- Windows launch, test and distribution `.bat` scripts run from `tools/`.
  The shell launch/test scripts target Linux; macOS runs the built app bundle.
- Distribution outputs go under `binary_distrib/<platform>/`. macOS packaging
  uses the `macosx64` platform name, including for arm64 builds.

## Source map

JCEF connects the Java API to CEF C++ through JNI.

- `java/org/cef/CefApp.java` owns process lifecycle and `CefAppState`.
  `CefClient.java` dispatches callbacks to registered handlers.
- `java/org/cef/browser/` contains `CefBrowser`, the windowed (`CefBrowserWr`)
  and off-screen (`CefBrowserOsr`, using JOGL) implementations and their factory.
  `browser/mac/CefBrowserWindowMac.java` provides additional macOS integration.
- `java/org/cef/handler/` contains callback interfaces and no-op adapters;
  `callback/`, `misc/` and `network/` contain supporting types.
- `native/*_N.cpp` implements Java native methods. The `_N` Java class suffix
  is a convention; classes such as `CefApp` also declare native methods.
- Native handler files receive CEF callbacks and dispatch into Java through
  `jni_util.{h,cpp}` and `jni_scoped_helpers.{h,cpp}`.
- Platform sources use `_linux.cpp`, `_mac.mm`, `_win.cpp` and `_posix.cpp`,
  plus `temp_window_*` and `critical_wait_*` files. `APPEND_PLATFORM_SOURCES`
  selects them in [native/CMakeLists.txt](native/CMakeLists.txt).
- `native/jcef_helper.cpp` supplies the executable used for Chromium child
  processes.
