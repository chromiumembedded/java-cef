# Contributing to JCEF

Contributions to JCEF are made under the [BSD license](LICENSE.txt). Start with
[branches and building](docs/branches_and_building.md) for setup and
[contributing with Git](docs/contributing_with_git.md) for the pull request
workflow. Reviewers should use the [review guidance](docs/review-guidance.md).
Use the [plan guidance](docs/plan-guidance.md) for work that needs an execution
plan or a handoff across sessions.

Create or find an issue for each distinct change and describe a concrete
problem and reproduction or use case. Target the current master branch unless
fixing a release-branch bug. Include the JCEF revision, CEF binary distribution
version, operating system, architecture, JDK and compiler versions in build or
runtime reports. Use the [JCEF
forum](https://www.magpcss.org/ceforum/viewforum.php?f=17) for usage questions.
Keep changes focused and preserve unrelated local edits.

## Code changes

- **Approve public contracts first.** Changes to public Java or native APIs,
  JNI signatures, ABI, options, configuration contracts or documented behavior
  require explicit human approval of the contract, compatibility impact and
  validation plan before implementation. Resolve known changes during planning
  and record the decision. General task authorization, plan acceptance and
  automated review do not substitute for specific approval. Pause affected work
  for newly discovered changes and obtain renewed approval if the contract changes.
- **Follow existing style.** Use Chromium style for C++, Objective-C++ and Java,
  and YAPF for Python. From the root, run `tools/fix_style.sh <path>...` or
  `tools\fix_style.bat <path>...` on Windows, then inspect the diff. CMake
  downloads clang-format into `tools/buildtools/` during configuration.
- **Preserve platform behavior.** Keep shared code portable and preserve
  entrypoints, helper processes, thread requirements and object ownership.
  Review both sides of callback and native method changes across Java, JNI and CEF.
- **Regenerate JNI headers.** Use `tools/make_all_jni_headers.sh <platform>`
  for all listed classes, or
  `tools/make_jni_header.sh <platform> <fully.qualified.Class>` for one class.
  On Windows, run the matching `.bat` filenames from `tools/`. These scripts use
  `javah`; newer JDKs need a `javac -h` workflow with matching declarations
  verified. Update both `tools/make_all_jni_headers.*` lists for new JNI-bound
  classes and include regenerated headers with declaration changes.
- **Make failures actionable.** Explain what failed and include the affected
  file, operation or expected value. Preserve useful underlying errors, suggest
  recovery where possible and return a nonzero exit status from failing tools.
- **Preserve attribution.** Follow neighboring files' CEF copyright and BSD
  license headers, referencing `LICENSE.txt`. Use the creation year for new files;
  preserve upstream years and third-party notices. Keep shebangs and XML
  declarations first. Strict JSON, binaries and verbatim license/notice texts
  retain attribution in accompanying licenses or upstream metadata. Source
  templates must retain appropriate headers in their outputs. Preserve vendored
  licenses and notices, including CEF, JOGL, JUnit, appbundler and
  [YAPF](tools/yapf/LICENSE).
- **Edit maintained inputs.** Avoid hand-editing downloaded dependencies,
  generated build files, caches or packaged copies; regenerate JNI headers as
  described above.
- **Keep CEF integration distribution-based.** Review version changes in
  [CMakeLists.txt](CMakeLists.txt) with their Java/JNI mappings, following the
  [CEF update process](docs/cef-update.md). The normal build must not require
  a Chromium source checkout.
- **Follow the [AI policy](AI_POLICY.md).** Contributors remain accountable for
  AI-assisted work and must provide the required disclosure.
- **Keep local artifacts untracked.** Exclude downloaded dependencies, runtime
  profiles and generated outputs. Use ignored `tmp/` for task-local plans, logs
  and review records.

### Choose test coverage

- **Inspect existing coverage first.** Check assertions, fixtures and discovery
  in [JUnit tests](java/tests/junittests) and the [simple](java/tests/simple)
  and [detailed](java/tests/detailed) apps. Extend the owning test where possible.
  Choose the closest useful test level; justify runtime, compute and peak disk
  costs against distinct coverage gained. Prefer deterministic signals over
  sleeps and avoid redundant cases or unjustified full matrices.
- **Use shared CEF setup.** Tests that initialize CEF use
  [TestSetupExtension](java/tests/junittests/TestSetupExtension.java) for startup
  and shutdown. Verify that new tests compile and are discovered by the runner.
- **Rebuild and exercise affected behavior.** Follow
  [building and running](docs/branches_and_building.md#building), including
  relevant failure and cleanup paths. For lifecycle or native integration
  changes, smoke-test launch, browser creation and shutdown. Exercise windowed
  and off-screen rendering when affected.
- **Run platform-appropriate tests.** After compiling Java, run
  `tools/run_tests.sh linux64 Release` from the root on Linux, or
  `run_tests.bat win64 Release` from `tools/` on Windows. Match platform and
  configuration to the build. Both runners select `tests.junittests` and accept
  extra JUnit console arguments. They provide no macOS bundle test workflow;
  validate through the app bundle and document any separate JUnit launch setup.
- **Qualify results precisely.** Use the required desktop session and native
  dependencies. Reproduce sandbox or display failures in the required host
  environment before treating them as defects. Report commands, source/build
  identity, platform, JDK, results and limits. Compilation does not establish
  runtime behavior, and one platform's success does not qualify the others.

## Documentation

- Keep checked-in Markdown useful to people using or developing JCEF. Omit
  agent bookkeeping and review history. Keep internal CI details, endpoints,
  credentials and operational instructions in their owning repositories; use
  portable commands and neutral examples in public guides.
- Give each topic one authoritative location. Keep implementation details in
  comments beside the code and substantial runnable examples in maintained
  source files; link to them from guides. Extend existing guides, keep the
  README as the overview and link upstream references. When consolidating,
  preserve unique facts and update links to moved content and heading anchors.
- Explain prerequisites, readiness checks, commands, expected outputs and next
  steps. Distinguish source-build, binary-distribution consumer and application
  runtime requirements. Describe automatic setup as automatic.
- Put the common, platform-neutral workflow first, followed by options, edge
  cases and labeled platform-specific instructions. State requirements near
  the start, once per guide, and qualify platform support explicitly.
- Use descriptive headings and one idea per paragraph. Use numbered lists for
  ordered steps, bullets for parallel facts and tables for comparisons. Keep
  explanations and command examples concise.
- Write plain, direct sentences. Define terms on first use and use them
  consistently. Use present tense for behavior, state availability separately
  and distinguish requirements, options and untested assumptions.
- Update documentation with the behavior it describes; TODOs do not replace
  instructions for delivered functionality. Verify commands, defaults, outputs
  and limitations against the implementation, and check links and whitespace.
  Documentation-only changes do not require a native rebuild.
- Wrap Markdown consistently with surrounding prose; the source formatter does
  not process Markdown.

## Commit messages

Use a one-line summary in the imperative, followed by a blank line and a longer
description:

```text
Summary of change (one line)

Longer description of the change: why it is made, relevant context if
it is part of a series, previous behavior, and newly introduced
differences, as appropriate.
```

Keep message lines within 72 columns for easier log viewing in terminals.
Normally end the first line with `(fixes #x)` when the change resolves an issue
or `(see #x)` for related context. Put incidental issue references in the body
when they relate to only part of a larger commit.
Include meaningful validation and any required trailers, such as `Assisted-by`
under [AI_POLICY.md](AI_POLICY.md).
