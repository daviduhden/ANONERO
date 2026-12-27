---
name: agent-coordination
description: "Use when starting any independent prompt, coordinating parallel subagents, enforcing sequential prompt handling and synchronization barriers, recovering after context compaction, or reviewing agent execution policy. Applies to every delegated task; not for product wallet, network, or cryptographic behavior."
---

# Agent execution and subagent coordination

This skill is the operational procedure for `AGENTS.md` §9. The root contract remains
normative; this file explains how to apply it across phases, host capabilities, and
edge cases. Product and subsystem rules remain in the closest `AGENTS.md` and domain
skills.

## When to use

- Initial reconnaissance for every prompt, including a one-file change.
- Launching, supervising, resuming, integrating, or closing subagents and descendants.
- Handling multiple prompts, clarifications, cancellations, context compaction,
  background commands, or a blocked worker.
- Reviewing changes to repository agent instructions or delegation behavior.

Pair this procedure with the relevant [domain skills](../../SKILLS.md).

## Read first

- `AGENTS.md` (especially §§5–6, §8.1, and §9)
- `.agents/SKILLS.md`
- The closest directory `AGENTS.md` for every owned path
- The matching domain skill for each work unit
- `.agents/validation.md` when changing persistent instructions

## Invariants

- The root `AGENTS.md` §9 rules MUST be followed even when the host has no subagent,
  task-list, cancellation, or close API. Use the remaining supported mechanisms,
  perform only the affected work directly, state the exact host limitation, and never
  pretend a missing operation occurred. Missing close or task tracking does not
  override subagent use when subagents are supported.
- Start multiple read-only investigators for every independent prompt when
  supported, in batches if necessary. Distribute substantial implementation.
  Serialize coupled writes even when discovery runs in parallel. Inherit
  the active restrictions and permission scope. Authority expires with the
  prompt. Only the main agent can perform expressly authorized Git or CI writes.
- These instructions govern agent decisions within the host's available
  controls. Markdown cannot schedule or enforce a host queue.
- A subagent is not complete evidence. The main agent MUST collect its result, inspect
  the actual files or artifact, integrate it, and verify it before completion.

## Prompt order and parallel work

One prompt owns the task register until all of its work is closed.
Within it, run independent investigations together and distribute
substantial edits by file ownership. Every worker inherits the same
restrictions and cannot spend the main agent's permissions. Do not
inspect, plan, delegate or start the next independent request while
the active one is open. A clarification updates the current register.
These rules govern scheduling choices available to agents. They cannot
lock or reorder a host queue.

## Input triage

Classify every incoming user message before changing the plan:

| Input | Required handling |
| --- | --- |
| New independent prompt while a prompt is active | Leave it in the host queue; if the host has no queue, record it in the task register as deferred and re-check pending input after compaction. Do not start, plan implementation, delegate, or mix it with the active prompt. Process it FIFO only after the active prompt passes the completion gate. |
| Clarification of the active task | Apply immediately; update the task register and ownership plan; send the clarification immediately to every affected running subagent and reflect it in future briefs; recheck conclusions and work that depended on the ambiguity. |
| Extension of the active task | Add it to the active task register and ownership plan; send affected changes immediately to every affected running worker, reflect them in future briefs, and recheck affected work and conclusions; keep the active prompt open until integrated and verified. |
| Correction of current instructions | Replace the superseded assumption immediately; update the task register and ownership plan; send the correction immediately to every affected running subagent and reflect it in future briefs; redo affected reviews, work, and conclusions. A correction that conflicts with root anonymity, privacy, security, or Git rules is a conflict to report, not a local workaround. |
| Explicit interruption, cancellation, or priority change | User instruction takes precedence. A priority change affecting the active prompt reorders its units; switching to a different independent task waits unless the user explicitly cancels the active prompt. On interruption or cancellation, stop or cancel active subagents, descendants, and internal processes when the host permits; preserve partial results and report cancelled versus completed work. If a worker cannot be stopped, record its session ID and status, do not claim it stopped, report every still-active worker explicitly, and continue observing it or its terminal state when the host permits. Do not start a queued independent prompt as part of the cancelled task. |

## Task register

Maintain the register with the host's planning tool when available; if none exists,
keep it in working context and restate it after compaction or before long waits. An
external non-repository scratch area MAY be used only when the host provides one and
without secrets or wallet data; otherwise state the reduced compaction-recovery
limitation. Do not add a temporary tracking file to the repository. For each unit record the ID, objective, owner, dependencies,
scope, state, result, checks pending and blockers. Preserve prompt constraints,
worker IDs, descendants and the integration state across compaction. Use stable identifiers such
as `T1` and descendant `T2.1`, and keep status transitions truthful: `COMPLETED` means
the owner finished its unit, not that it is integrated; `INTEGRATED` means the main
agent reviewed and merged it; `VERIFIED` means required authorized checks and
independent review passed. Never relabel `FAILED`, `BLOCKED`, or `CANCELLED` as
`COMPLETED` to satisfy the final checklist.

## Procedure

### Delegation procedure

1. **Define the active prompt.** Restate every requirement, constraint, forbidden
   action, and expected final report internally or in the register.
2. **Reconnoiter in parallel.** Launch read-only investigators for architecture,
   affected constraints, dependencies, risks, and test/CI coverage. Give each a
   bounded scope and require file/line evidence and uncertainty.
3. **Consolidate before writing.** Collect every investigator result, resolve
   contradictions, identify file ownership, and sequence any shared-interface changes.
4. **Assign write scopes.** Give each writer exclusive ownership of files/components.
   If two units need the same file, keep one writer and have the other provide analysis,
   a proposal, or wait for a later phase. Do not allow concurrent edits to one file.
   Treat coupled files that must change together (such as a skill plus
   `.agents/SKILLS.md`, or a Kotlin model plus its JNI constructor contract) as one
   ownership unit or sequence them. Do not let parallel writers mutate overlapping
   files or paths, share the Git index/staging area, or run a check that reads moving
   files.
5. **Use successive batches at the concurrency limit.** Fill free slots with the next
   independent task from the approved plan. Never abandon queued units because a launch
   limit is temporarily reached.
6. **Continue useful work while workers run.** The main agent SHOULD perform useful
   non-overlapping work, such as analyzing another part, preparing integration/review
   criteria, or inspecting existing repository state. It MUST NOT modify a file owned
   by an active writer.
7. **Integrate as results arrive, but do not finalize early.** Check each report against
   the brief and actual diff. Reject unverified claims, fix incomplete work, and update
   the register.
8. **Launch independent reviewers after implementation.** Prefer reviewers who did not
   implement the change. Review the integrated result, not just isolated patches.
9. **Run the synchronization barrier.** See the next section before any final response.

### Subagent brief checklist

A brief MUST include:

- objective and success criteria;
- read-only or exclusive write paths/components;
- applicable root/directory `AGENTS.md`, skills, and invariants;
- dependencies and boundaries with other workers;
- explicit prohibitions: no local build/tests; no secrets or profile leakage; subagents
  MAY perform read-only Git inspection (`status`, `diff`, `show`, `log`, `ls-tree`) but
  MUST NOT mutate the index, history, branches, tags, submodule state, or Git configuration
  and MUST NEVER run Git commit/push/tag/publish/release operations, workflow
  dispatch, or any GitHub API mutation regardless of authorization — only the main
  agent may execute an explicitly authorized operation itself;
- required evidence format (file/line facts, commands run, static vs inferred vs
  unverified conclusions, blockers, and background operations terminated or reported
  with command, identifier, and status);
- authorization required before creating descendants; any descendant MUST be reported
  immediately with session ID and status and repeated in the completion report;
- instruction not to finish while it has active descendants or unintegrated results.

Do not put secrets, wallet data, credentials, or unrelated user data in a brief.

## Mandatory synchronization barrier

Before every final response, execute the synchronization barrier below for every
worker of the active prompt and all its descendants. The barrier is transitive: a
parent cannot finish while descendants run or their results remain unintegrated, and
the main agent cannot accept a parent's completion without observable descendant
state. Subagents must have explicit main-agent authorization to create descendants and
must report each one immediately with session ID and status. If a host hides
descendants, require the parent's attestation of every descendant and inspect its
evidence; missing or unverifiable attestation blocks completion.

Operational checks:

- Query host-provided status; wait with completion notifications or blocking wait
  mechanisms rather than treating a timeout as completion.
- Inspect every changed/generated file for conflicts, secrets, unrelated edits, profile
  leakage, fail-open behavior, and missing documentation.
- Resolve errors, repeat affected reviews, integrate compatible changes, then re-read
  the final diff; verify only with authorized checks against a quiescent working tree.
- Confirm the active worker set is empty and close finished workers when possible.

Prohibited barrier shortcuts:

- ending the response while a background subagent is still running;
- assuming a subagent finished because its last message stopped updating or a timeout
  expired;
- cancelling workers to meet a self-imposed deadline;
- accepting a parent subagent's completion while its descendant runs or its changes are
  unintegrated;
- leaving a failed unit unassigned or transferring it to a later prompt;
- presenting a partial result as final or asking the user to wait after a final answer.

## Failure, blocked, and timeout handling

If a worker fails, blocks, returns an insufficient result, is confirmed stuck by the
host, or an independent review identifies a regression:

1. Inspect its actual changes and partial evidence before deciding anything.
2. Preserve valid work; do not discard working tree changes just to restart cleanly.
3. Check whether the brief was ambiguous or missing an instruction; correct it.
4. Resume the same worker when the host supports continued sessions and its context is
   usable; otherwise reassign to a fresh worker with the corrected brief.
5. Before reassigning a unit or completing it directly, cancel the original worker when
   supported and confirm it stopped, or continue supervising and collecting its result.
   Never start a replacement writer while the original worker remains active.
6. Complete the work directly if delegation cannot finish it, then rerun affected
   checks and independent review.
7. Change strategy after repeated failures; avoid unbounded retries with identical
   instructions.
8. If materially impossible, record a concrete blocker, complete all independent
   tasks, keep no orphaned workers, and label the blocked objective `BLOCKED`, not
   `COMPLETED`.

If a worker stays unresponsive and the host has no cancellation or close mechanism,
record the blocker and observable state, preserve partial results, and ask the user for
an explicit decision. If the host still cannot cancel or close it, report only a
blocked/incomplete result naming the unresolved worker and limitation; never claim an
empty active set or completion.

A timeout expiry means “continue supervising or investigate,” never “the agent
finished” or “cancel it.”

## Background operations

Track local processes, async shell commands, scripts, static-analysis jobs, generated
files, delegated operations, and authorized remote/CI verification or build/test jobs
(never local builds or local tests) in the same register as subagents. Before
finalizing:

- confirm every operation required by the active task has terminated;
- read and review its output, exit status, and generated files;
- resolve failures or mark a real blocker;
- cancel or clean up unwanted operations when the host permits;
- respect an explicit user request to leave a required service running or not to wait
  for a workflow dispatch authorized under `AGENTS.md` §6.

Never run a local build or test. Do not trigger CI, change remote workflow state,
commit, push, tag, or publish except as permitted by explicit authorization under
`AGENTS.md` §6 and §8.1.

## Context compaction and long sessions

A compaction or long interruption does not end the prompt. After compaction:

1. Re-read `AGENTS.md` §9 and the relevant directory instructions/skills.
2. Reconstruct the active prompt requirements and task register; check repository
   status and diff so pre-existing user changes and already-made edits are preserved.
3. Query existing subagent sessions and background operations before launching
   replacements. Recover a running worker rather than duplicating its work.
4. Identify completed, integrated, pending, failed, and blocked units, then continue
   from the last verified point.
5. Do not reduce scope, repeat completed research, or convert the requested
   implementation into a proposal.
6. Re-run the synchronization barrier before the eventual final response.

## Scenario playbook

| Scenario | Required response |
| --- | --- |
| Main agent finishes its part before subagents | Do useful non-overlapping work or wait. Do not send a final response. Collect and integrate every result, verify the empty active set, then run the completion gate. |
| One subagent takes much longer than the others | Keep it active, supervise progress, continue independent useful work, and check for a concrete blocker. Do not cancel solely for duration. If it is truly failed or stuck, follow the failure procedure without starting a replacement writer while it remains active, then integrate its result before finalizing. |
| A subagent fails during implementation | Inspect its changes and partial results, preserve valid edits, correct the brief or fix the defect, resume/reassign or finish directly, and repeat affected integration and independent review. |
| A subagent creates descendants | Treat descendants as part of the prompt tree. The parent cannot finish while descendants run or results are unintegrated. Inventory them, wait for and review their results, and confirm no descendant remains active before finalizing. |
| Concurrency limit is reached | Queue remaining independent units in the register and launch later batches as slots free. Keep working on useful authorized tasks; never abandon the prompt because a new worker cannot launch immediately. |
| Context is compacted during a long task | Reconstruct active requirements, register, repository state, and worker status; query existing workers before creating substitutes; continue from the last verified point; do not finalize or start a later prompt. |
| Another independent prompt is queued | Do not start, pre-plan, delegate, or mix it with the active prompt. Finish and synchronize the active prompt first, then process the next prompt FIFO. |
| User sends a clarification during execution | Incorporate it immediately, update the register and ownership plan, send it to every affected running subagent, reflect it in future briefs, and recheck affected work. If it conflicts with a non-negotiable repository invariant, stop and report the conflict. |
| Two subagents need the same file | Do not allow concurrent writes. Assign one writer, have the other return analysis/proposal or wait, coordinate shared interfaces, and sequence integration. |
| Independent review finds a regression | Treat the affected unit as failed/unverified, fix it or assign a correction, re-run affected verification and independent review, and do not finalize while the regression remains. |
| A timeout expires before the subagent finishes | Treat it as still active unless the host reports terminal status. Continue waiting/supervising, then collect and review its result. Never equate timeout with completion. |
| User explicitly cancels the active task | Stop/cancel active workers and descendants when supported, record partial work and cleanup status, do not start a queued prompt, and report cancellation honestly rather than claiming completion. If a worker cannot be stopped, record its session ID and status, report it explicitly as still active, continue observing it when the host permits, and do not claim cleanup completed. |

## Static checks

Only authorized static checks are permitted; do not run builds or tests locally.

```sh
python3 scripts/validate-agent-knowledge.py --scope worktree
git diff --check
git status --short
```

For an authorized committed-range review, use:
`python3 scripts/validate-agent-knowledge.py --scope range --base BASE --head HEAD`.
Review AK004 warnings manually; textual size does not prove relevance. The validator
checks structure, links, substantive updates, and basic opposed directives; it does not
prove semantic consistency or runtime behavior.

## Completion criteria

- [ ] Every active-prompt requirement reviewed.
- [ ] All feasible tasks in active non-cancelled scope completed; blockers and
      cancelled/partial work documented honestly; cancelled scope not labeled complete.
- [ ] No unsupervised delegated task.
- [ ] No active subagent or descendant from the prompt, unless the unresolved-worker
      exception is reported as blocked/incomplete naming the worker and host limitation.
- [ ] Real blockers documented; no blocked objective claimed complete.
- [ ] All results collected and modifications reviewed.
- [ ] Compatible changes integrated; conflicts resolved.
- [ ] Errors within scope fixed; potential regressions checked.
- [ ] Only authorized verification performed.
- [ ] Pre-existing user changes preserved.
- [ ] No unexplained internal/background operation pending.
- [ ] Final repository state checked.
- [ ] No later independent prompt started.
- [ ] Final response confirms no active subagents or descendants remain, or under the
      unresolved-worker exception reports a blocked/incomplete result naming the
      worker and host limitation without claiming an empty set or completion; when
      applicable it reports files, instructions, contradictions removed, skills,
      verification, host limitations, blockers, cancelled/partial results, and cleanup
      status.

## Maintenance & Continuous Learning

When this subsystem changes, reconcile this procedure with the implementation and
record reusable constraints, root causes and remaining verification limits. Check the
closest AGENTS.md and the skills index for stale guidance. Run the read-only
`python3 scripts/validate-agent-knowledge.py --scope worktree` before review; inspect
AK004 warnings for relevance and run regression tests only in authorized CI.

Keep normative rules centralized in `AGENTS.md` §9 and use this skill for operational
detail, host-capability handling, and the scenario playbook. Update both files when an
invariant or host behavior changes. Recheck the playbook when a host adds, limits, or
hides subagent, task-tracking, cancellation, or close mechanisms. Verify that Codex,
OpenCode, and any host with or without subagent support receive the same
prompt-sequencing and synchronization requirements through root `AGENTS.md`.
