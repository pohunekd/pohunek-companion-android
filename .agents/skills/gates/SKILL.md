---
name: gates
description: >-
  Run the pohunek-companion-android gate set (Spotless, detekt, Android lint,
  unit tests, assembleDebug, check-fastlane) locally and report each gate's real result. Use
  before any commit, push, or claim that a change builds or is done.
---

# gates

Run `scripts/gates` from the repository root (or the worktree root); do not
substitute an ad hoc command and call it the gate set. It runs through
`scripts/dev` (the toolchain container) and executes, in order: Spotless
(ktlint) check, detekt, Android lint, unit tests, `assembleDebug`, and `scripts/check-fastlane` (the store listing). It
records each exit code, prints a per-gate summary, and exits non-zero if any
gate failed.

Before the first Gradle gate it verifies the staged libghostty-vt and builds it
when it is missing or stale (`scripts/build-libghostty-vt`, as CI does), so a
fresh worktree needs no manual step: the run prints whether the prerequisite was
verified or built, and a fresh one spends about a minute on the fetch.

- Read the summary, not a piped tail of the output: report each gate as
  `passed` or `failed (exit N)` exactly as printed.
- A formatting failure is fixed with the Spotless apply task through
  `scripts/dev`; then rerun the gates.
- Never mark a gate passed that did not run, and never weaken a lint, detekt
  rule, or test to get green.
