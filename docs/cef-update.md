# Updating CEF in JCEF

A CEF update changes the binary distribution pin and adapts JCEF's Java API,
JNI bridge and native implementation to that version. Some updates need only
the pin; compilation alone does not establish API or runtime compatibility.
Follow [contribution guidance](../CONTRIBUTING.md#code-changes) for public
interface approval, source formatting and JNI header regeneration.

## Select and update the pin

1. Record the current JCEF revision and CEF version, then select the target
   release and confirm that its binary distributions cover the required
   platforms and architectures. Use the distribution index referenced by
   [DownloadCEF.cmake](../cmake/DownloadCEF.cmake).
2. Update the default `CEF_VERSION` in [CMakeLists.txt](../CMakeLists.txt).
   Preserve the full version, including the CEF revision and Chromium version:
   `<cef-version>+g<cef-revision>+chromium-<chromium-version>`.
3. Reconfigure `jcef_build/` using the existing generator and architecture;
   follow the [build instructions](branches_and_building.md#building).
   Check for an old `-DCEF_VERSION` override in `CMakeCache.txt`: it takes
   precedence over the checked-in default. Remove that override or update it
   deliberately, and verify that the resulting `CEF_ROOT` selects the target.

Configuration downloads and extracts the selected distribution into
`third_party/cef/`, imports its CMake support and regenerates
`native/jcef_version.h`. The downloader fetches the distribution's `.sha1`
sidecar to verify a new archive download; there is no separate checked-in CEF
checksum pin to update. Do not commit downloaded distributions or the generated
version header.

The clang-format hashes under `tools/buildtools/` are separate tool pins;
recent CEF updates do not change them automatically. Update them only when a
formatter update is needed, with consistent platform coverage and provenance.
Do not replace vendored dependencies or tooling merely because CEF changed.

## Adapt the integration

Compare the old and target distributions' public headers, CMake support and
runtime requirements. Review all intervening changes when skipping releases.
Use compiler errors to find changed declarations, then inspect related Java
types, JNI conversions, callbacks and examples for changes compilation cannot
detect.

| Area | What to check |
| --- | --- |
| Enums and constants | Compare names, explicit numeric values, removed entries and range sentinels. Audit the complete target error list (`include/base/internal/cef_net_error_list.h`), keeping `CefLoadHandler.ErrorCode` and `NewJNIErrorCode` in `native/jni_util.cpp` synchronized. |
| Callbacks and methods | Update native declarations and definitions, Java interfaces and adapters, `CefClient` forwarding, JNI method descriptors and arguments, and affected callers. New native parameters need not always be exposed in Java, but forwarding must match the intended Java contract. Regenerate JNI headers when native Java declarations change. |
| Settings and value types | Review added, removed or renamed fields and their Java/native conversions, defaults and ownership. |
| Browser and process behavior | Check runtime style, native window embedding, DevTools, popups, cache paths, POSIX signal handling, startup and shutdown. Update examples and API documentation when behavior changes. |
| Build and distribution layout | Check includes, linked libraries (including sandbox support), helper executables, framework/resources and packaging inputs against the new CEF distribution. Keep platform branches consistent with their actual requirements. |

Preserve Java compatibility where practical. An upstream removal does not by
itself require removing an existing public Java constant; distinguish a retained
compatibility value from an obsolete native reference that no longer compiles.
Record intentional API or behavior changes and obtain the approval required by
the contribution guide.

## Build and validate

Use the existing [build and launch workflow](branches_and_building.md#building)
and [test coverage guidance](../CONTRIBUTING.md#choose-test-coverage). For a CEF
update, the validation record must cover:

1. **Native and Java builds against the target.** Reconfigure and rebuild the
   native library and helpers. Compile Java separately on Linux/Windows;
   macOS builds Java and the app bundle through Ant. Verify the loaded CEF
   version, not just the configured pin; the detailed sample prints
   `CefApp.getVersion()` at startup.
2. **Mapping and signature checks.** Compare changed enums and numeric values
   against the target headers, and verify both directions of affected JNI
   conversions. Check callback descriptors, return values and arguments.
   Exercise changed behavior with focused tests; add coverage for distinct gaps.
3. **Browser smoke tests.** Launch the simple and detailed samples where the
   platform launch workflow supports them. Confirm browser creation,
   navigation, rendering and orderly shutdown. On macOS, the built app bundle
   launches the detailed sample; document any separate simple-sample setup.
   Exercise both windowed and off-screen rendering, plus affected features
   such as popups, DevTools, downloads or error callbacks.
4. **JUnit coverage.** Run the existing JUnit suite through the platform
   runners described in the contribution guide. Record test counts and skips.
   The current runners do not supply a macOS bundle launch workflow; report
   that limitation rather than treating the sample smoke as JUnit coverage.
5. **Distribution checks.** Create the Release distribution using the
   [packaging workflow](branches_and_building.md#packaging). Launch its sample
   from a separate directory to check that the new CEF runtime, resources and
   helpers are included without relying on checkout build paths.

Record the JCEF revision, full CEF version, OS/architecture, JDK, compiler,
configuration, commands and outcomes. Validate Windows, Linux and macOS for a
cross-platform update; mark unavailable platforms or architectures as untested
and identify outstanding qualification before claiming support. Additional
consumer-application testing is useful evidence, with its scope stated.

Before submission, format changed source files, check whitespace and review
the complete diff under [review guidance](review-guidance.md). Include only the
pin, required compatibility changes, tests and documentation; keep build
outputs and downloaded dependencies untracked.

## Commit message

Use `Update to CEF` followed by the full selected version. Apply the
[issue-reference convention](../CONTRIBUTING.md#commit-messages) at the end of
the first line when applicable.

```text
Update to CEF <full-cef-version>

Describe required API, JNI, build or runtime adaptations and their reason.
Call out compatibility decisions and user-visible changes.

State the builds, samples, JUnit and distribution checks actually run,
including platforms/configurations and any untested coverage.
```

Replace the placeholders with the actual changes and results. A pin-only
update can omit the adaptation paragraph. Keep body lines within 72 columns
and include any trailers required by [AI_POLICY.md](../AI_POLICY.md).
