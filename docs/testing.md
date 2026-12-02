# Testing JCEF

Build JCEF using the [build instructions](branches_and_building.md#building).
For CEF version changes, also follow the
[update validation requirements](cef-update.md#build-and-validate).

## Choose test coverage

- **Inspect existing coverage first.** Check assertions, fixtures and discovery
  in [JUnit tests](../java/tests/junittests) and the [simple](../java/tests/simple)
  and [detailed](../java/tests/detailed) apps. Extend the owning test where possible.
  Choose the closest useful test level; justify runtime, compute and peak disk
  costs against distinct coverage gained. Prefer deterministic signals over
  sleeps and avoid redundant cases or unjustified full matrices.

## Run tests

- **Use shared CEF setup.** Tests that initialize CEF use
  [TestSetupExtension](../java/tests/junittests/TestSetupExtension.java) for startup
  and shutdown. Verify that new tests compile and are discovered by the runner.
- **Keep fixture requests local.** Register and navigate to matching HTTPS
  URLs under `.test`. HTTP upgrades can change the URL before resource lookup.
  The shared browser fixture disables network fallback for unhandled resources.
- **Rebuild and exercise affected behavior.** Follow
  [building and running](branches_and_building.md#building), including
  relevant failure and cleanup paths. For lifecycle or native integration
  changes, smoke-test launch, browser creation and shutdown. Exercise windowed
  and off-screen rendering when affected.
- **Run platform-appropriate tests.** After compiling Java, run
  `tools/run_tests.sh linux64 Release` from the root on Linux, or
  `run_tests.bat win64 Release` from `tools/` on Windows. Match platform and
  configuration to the build, using the
  [target platform names](branches_and_building.md#building). The runners select
  `tests.junittests` and accept extra JUnit console arguments. See below for macOS.

The Windows runner uses separate JVMs for the OSR-enabled suite and tests tagged
`windowed-input`. The latter disable OSR support to select the existing windowed
message loop required for native input. Extra JUnit filters apply to both runs.
With `--reports-dir`, XML reports go into `osr` and `windowed` subdirectories.

When running real-input focus and activation tests through Windows Remote
Desktop, keep the local mouse cursor outside the RDP window's desktop area
until the tests finish. Keep the session connected. RDP cursor updates can
override `Robot.mouseMove()`, sending clicks and keyboard input to another
window and causing misleading focus failures.

### macOS JUnit runner

Build the selected configuration first. With Python 3 and an active macOS
desktop session, run from the checkout root:

```sh
tools/run_tests.sh macosx64 Release
tools/run_tests.sh macosx64 Release --include-classname '.*FocusHandlerTest'
```

`macosx64` is the legacy script platform name for both Intel and Apple Silicon;
the configured build selects the CPU architecture. The runner reuses
`jcef_build/native/Release/jcef_tests.app`, refreshing its configuration when
needed and linking to the existing build's JARs, native library and framework.
It preserves the built app's JVM options and helper bundle identifier. It does
not rebuild JCEF; rebuild after source changes. Only one test run per build
configuration can use the bundle at a time.

Each run uses a temporary CEF cache, removes it on exit and disables saved-window
restoration for the test process. Additional arguments go to the JUnit console;
test failures and launch errors return a nonzero exit status. Check the reported
test counts to verify discovery. JUnit tests do not necessarily create a visible
browser window; use the samples to exercise rendering and interaction.

### Tooling regression checks

Run architecture selection and distribution staging checks from the root:

```sh
python3 -m unittest discover -s tools -p platform_test.py
```

These tests exercise CMake in script mode and stage launchers and README files.
They do not download CEF or establish native build/runtime support for the
simulated targets.

## Report results

Use the required desktop session and native dependencies. Reproduce sandbox or
display failures in the required host environment before treating them as
defects. Report commands, source/build identity, platform, JDK, results and
limits. Compilation does not establish runtime behavior, and one platform's
success does not qualify the others.

## macOS sample troubleshooting

The macOS build creates the detailed sample app at
`jcef_build/native/Release/jcef_app.app`. See the
[launch instructions](branches_and_building.md#building).

After repeated crashes, macOS may display a recovery dialog asking whether to
reopen windows, delaying startup before the sample creates a browser window.
Quit any running sample, then disable saved-window restoration for one
diagnostic launch:

```sh
open jcef_build/native/Release/jcef_app.app --args -ApplePersistenceIgnoreState YES
```

This flag applies only to that process. It does not change system preferences
or fix the crash that triggered the recovery dialog.
