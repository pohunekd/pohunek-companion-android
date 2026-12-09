---
name: deliver-issue
description: >-
  Take one pohunek-companion-android issue from intake to a merged, verified, closed
  result without asking the owner: claim it, implement in a worktree, pass the
  gates, get an independent self-review, open the PR, wait for CI, squash-merge,
  verify main, and file every problem met on the way. Use when handed an issue
  ("deliver #N", "dotáhni #N") or when picking the next ready issue.
---

# deliver-issue

The issue's DoD is the contract. Follow `.agents/instructions/workflow.md`
(autonomy, file-don't-fix, merge bar) and the github-workflow skill for every
GitHub write. Never end a turn waiting on the owner; wait for CI with a
background watch so its completion resumes the work.

## 1. Intake

1. Read the issue body and all comments. If it is assigned to someone else,
   `In Progress`, `blocked`, or `needs-decision`, pick another issue.
2. If the DoD is missing or not checkable, rewrite the body into the template
   shape first and record `Decision (autonomous): ...` for anything you had to
   interpret. If the issue is too large for one PR (soft limit in
   `.github/agent-workflow.json`), split it with the plan-epic skill and deliver
   the first sub-issue instead.
3. Assign yourself and set the project status to `In Progress`.

## 2. Implement

1. Create the branch `<n>-<slug>` from fresh `origin/main` in a worktree:
   `git worktree add ../pohunek-companion-android-worktrees/<n>-<slug> -b <n>-<slug> origin/main`.
2. Read `.agents/instructions/coding.md` and the parts of
   `docs/architecture.md` the issue touches.
3. Implement the whole DoD: no stubs, placeholders, or TODOs standing in for
   specified behaviour. Write tests only where the testing policy asks.
4. Anything outside the DoD that you notice: file it, do not fix it.
5. Parallel subagents are fine for independent parts; each owns separate
   files and gets the context it needs (issue, files, constraints, report
   format).

## 3. Verify

1. `scripts/gates` on the final revision; every gate passes.
2. Run the app for UI or integration changes through `scripts/ui-agent` and
   record what you observed; attach a screenshot for visible
   changes. Checks on the owner's phone are reported as such, in words only.

## 4. Self-review

Review the head that will merge, as merge bar item 2 in
`.agents/instructions/workflow.md` requires: give the issue and the full diff
(`git rev-parse HEAD`, `git diff origin/main...$(git rev-parse HEAD)`) to an
independent reviewer that did not write the code (a fresh subagent, or Codex
through the second-opinion or copilot-review route). Ask for correctness,
security, error handling, and DoD coverage findings with `path:line`. For each
finding: fix it, file it (out of scope), or reject it with evidence. Re-run the
gates when code changed, and name the reviewed head SHA in the PR's self-review
section: a commit that changes the change after the review needs the review
repeated, while a rebase that re-applies the reviewed commits without a new
resolution keeps it valid.

## 5. PR and CI

1. Commit (imperative subject, no trailers), push the branch, and open the PR
   with the template: `Closes #N`, DoD table, gate results, manual evidence,
   self-review outcome, filed issues.
2. Watch the PR checks (`gh pr checks <pr> --watch` in the background). On
   failure read the log (`gh run view <run> --log-failed`), fix the cause, and
   push. A failure unrelated to your diff is filed as an issue; rerun the job
   once, and if it fails again, mark your issue `blocked` on it.
3. If `main` moved, rebase onto the current `origin/main`, run `scripts/gates`
   on the rebased tree, push and wait for `ci` green at the new head (merge
   bar item 4, `.agents/instructions/workflow.md`).

## 6. Merge and close

1. Right before the merge, as merge bar item 4 in
   `.agents/instructions/workflow.md` requires, rebase onto the current
   `origin/main` and run `scripts/gates` on the rebased tree. If the rebase
   moved the head, push it and wait for `ci` green at the new head (merge bar
   item 1). Merge only with a command that refuses when `main` moved since
   that check:

   ```bash
   git fetch origin main && git merge-base --is-ancestor origin/main HEAD &&
     gh pr merge <pr> --squash --delete-branch --match-head-commit "$(git rev-parse HEAD)"
   ```

   If it is refused, `main` moved or HEAD is not the pushed PR head: rebase,
   gate, push, wait for `ci` green at the new head, and run the command again.
2. `git fetch` and confirm the squash commit is on `origin/main`; watch the
   `main` CI run for it. If it is red, fix `main` before anything else.
3. Confirm the issue closed and its project status is `Done`; add a final
   comment with the merged PR, DoD verdicts, and filed follow-ups.
4. Remove the worktree and local branch.

## Stop conditions

Stop only when the issue does not exist or has no actionable scope, a
credential or permission is missing, or a blocker you filed prevents all
progress. Record the stop as a comment with the handoff details, then report.
