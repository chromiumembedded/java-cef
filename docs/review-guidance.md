# Review guidance

Use this guide when reviewing code changes, whether as a human reviewer or a
review agent. Review the proposed behavior and its evidence independently of
the author's summary.

## Establish the scope

Read the applicable checkout instructions, [contribution
guidance](../CONTRIBUTING.md) and [AI policy](../AI_POLICY.md). Establish the
base revision, reviewed changes and intended behavior before drawing
conclusions. Preserve unrelated working tree changes.

Read the complete affected functions and relevant callers, tests and contracts.
For public Java or native interface changes, verify explicit human approval of
the specific contract under [contribution
guidance](../CONTRIBUTING.md#code-changes). Known interface changes must be
approved during planning, before execution. Agent review cannot supply that
approval; flag missing or exceeded approval and require affected work to pause
for human approval of newly discovered changes. Trace a concrete supported use
case through the change, including its failure and cleanup paths. Check whether
the implementation solves the stated problem and whether other behavior changes
are intentional. Ask for missing acceptance criteria when they materially
affect the verdict.

Use the maintained inputs to assess generated behavior. A generated diff alone
does not establish that its source or regeneration path is correct.

## Use the owning guidance

Apply the references relevant to the change; they own the detailed
requirements.

| Subject | Reference |
| --- | --- |
| Coding standards, compatibility and attribution | [Code changes](../CONTRIBUTING.md#code-changes) |
| Build prerequisites, launch and packaging | [Branches and building](branches_and_building.md), [CMake configuration](../CMakeLists.txt), [native targets](../native/CMakeLists.txt) |
| Test selection, placement, discovery and execution cost | [Choose test coverage](../CONTRIBUTING.md#choose-test-coverage), [JUnit tests](../java/tests/junittests) |
| Java interfaces and JNI implementation | [Java API](../java/org/cef), [native sources](../native), [JNI header generation](../tools/make_all_jni_headers.sh) |
| Git and pull request workflow | [Contributing with Git](contributing_with_git.md) |
| Documentation changes | [Documentation guidance](../CONTRIBUTING.md#documentation) |

For shared build or distribution paths, inspect `CMakeLists.txt`,
`native/CMakeLists.txt` and the affected `tools/` scripts and their consumers.
Check Java declarations, JNI signatures and native callback mappings together;
pay attention to thread affinity, Java references and CEF object lifetimes.

## Evaluate correctness and coverage

Follow data, state and ownership across component boundaries. Consider inputs,
observable outputs, errors, side effects, ordering, resource lifetime and
recovery. Check relevant compatibility and platform branches against their
actual callers and documented contracts. Distinguish a demonstrated defect from
a plausible risk that still needs evidence.

Map affected behavior to tests using [coverage-selection
guidance](../CONTRIBUTING.md#choose-test-coverage). Assess whether new tests
fill a distinct gap at the appropriate level and whether their runtime, compute
and disk costs are justified; avoid requesting duplicative or exhaustive
coverage without a corresponding guarantee. Confirm that existing assertions,
generated cases, fixtures, timeouts and platform conditions retain their
intent. Check that new tests are compiled and discovered by the JUnit runners,
including shared CEF startup and shutdown where needed. A test file that is
never executed does not provide coverage.

Use proportionate validation through the documented platform workflows. Inspect
the critical results yourself and reproduce checks where they are necessary to
support the review. Coordinate shared build outputs, dependency installs and
caches with other active work. Passing compilation or an aggregate count alone
does not prove the affected behavior is correct.

For a new tool or command, check its direct invocation as well as the relevant
integration path. Verify that the exercised code belongs to the reviewed
snapshot, including staged or installed artifacts where applicable. Treat
skipped, unavailable and simulated checks according to what they establish; do
not report them as successful native execution.

## Keep the review independent

An author must not approve their own implementation. Keep a review read-only
unless implementation work is also assigned. Report defects to the author; if
you implement a fix, have another reviewer assess that fix independently.
Approval applies to the reviewed snapshot. Reassess later edits that affect the
conclusion.

Report unrelated defects separately with their evidence. Do not expand a review
into unrequested fixes, refactoring, dependency upgrades or publication work.

## Report findings and the verdict

Lead with actionable findings, ordered by severity. Each finding should
identify:

- The file and line, affected behavior and concrete triggering conditions.
- The practical consequence and why it is caused by this change.
- The supporting reproduction, test result or source reasoning, with any
  uncertainty stated explicitly.
- The smallest useful correction or missing check, without prescribing
  unrelated redesign.

Separate blocking defects from optional suggestions. Avoid speculative findings
and formatting preferences already handled by the repository's tools. A
pre-existing defect is not a regression unless the change introduces or expands
its impact.

Finish with one verdict: **Approved**, **Changes requested**, or **Blocked on
required evidence**. State the reviewed scope, checks you ran, results you only
inspected and any remaining limits. If there are no findings, say so
explicitly. A missing required check limits the acceptance claim; it does not
itself prove a code defect. For an explicitly static review, state that scope
rather than implying runtime validation.
