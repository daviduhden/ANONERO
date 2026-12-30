---
name: agent-coordination
description: "Use at the start of every independent prompt, when delegating or resuming work, recovering after compaction, handling queued input, reviewing a worker or enforcing the final completion gate."
---

# Agent execution and subagent coordination

## When to use

Apply [AGENTS.md §9](../../../AGENTS.md#9-execution-and-completion-gate)
to every prompt, even a one-file change. Read this procedure alongside
the [skill catalog](../../SKILLS.md), [task register](../../TASKS.md),
[verification rules](../../verification.md) and the closest directory
instructions. For persistent instruction changes, also read the
[validation contract](../../validation.md).

## Prompt order and parallel work

One independent prompt is active at a time. Parallelism applies within
that prompt. Markdown governs agent decisions. It cannot change a
host's queue, concurrency limits, cancellation support or permissions.

| Incoming instruction | How to handle it |
| --- | --- |
| New independent prompt | Leave it queued in arrival order, even when it arrives during active work. If no host queue exists, record it as deferred. Do not start, plan or delegate it until the current prompt and all associated workers have passed the final gate. |
| Compatible recovered task | Recover only the earliest unfinished prompt or a compacted/resumed active prompt; never bypass an earlier deferred prompt. Check the implementation and carry forward unfinished parts as active work. Previous approvals expire with their task. |
| Clarification, correction or extension | Apply immediately to active work. Replace only conflicting assumptions. Update the record, notify affected workers and recheck results that depend on the change. |
| Changed priority or narrower scope | Reorder work or halt newly excluded writes. Preserve valid partial changes and record the precise restriction. Continue independent work within scope. |
| Explicit cancellation | Stop affected workers, descendants and commands where supported. Account for partial results and cleanup. Report cancellation without claiming completion. Do not start queued work as part of cancellation. |

Resolve ambiguity from the request and actual state. Do not guess missing
requirements or restart completed work. Raise any conflict with a wallet,
security or authorization safeguard before weakening it.

## Task register

The main agent supervises the work and maintains
[TASKS.md](../../TASKS.md) across sessions. Other workers report
findings to that supervisor without editing the register. Use host
task lists as a supplement. If the task forbids all file changes,
keep this record in session and report the restriction. Never treat
maintenance as an exception to a read-only request.

For each task record a stable ID,
source instruction, original objective, constraints, priority,
dependencies, files and owner. Include the current status, completed
work, remaining steps, acceptance criteria, evidence and any concrete
blocker. Common rules may be shared by reference.

| Status | Meaning |
| --- | --- |
| `PENDING` | Identified with an owner and a next step. A separate queued prompt stays deferred. |
| `ANALYZING` | Read-only discovery or feasibility check. |
| `IN_PROGRESS` | Authorized changes underway within assigned ownership. |
| `IMPLEMENTED` | Specific changes exist. A worker report alone cannot advance them beyond this state. |
| `REVIEWING` | Integration and independent review in progress. |
| `AWAITING_VALIDATION` | Reviewed changes need named evidence, such as a future authorized CI run or a device result. |
| `BLOCKED` | A real technical, permission or scope restriction prevents progress. Name it and continue unaffected work. |
| `COMPLETED` | The acceptance criteria for this specific task have evidence and all required reviews are complete. |
| `SUPERSEDED` | Replaced or explicitly canceled. Identify the decision or successor and any partial effects. |

Retain every resolution. Never delete an open objective, erase an earlier
blocker without recording its resolution or infer consent from status.
Update the register at assignment, material findings, integration,
handoff, interruption, compaction when possible, and final closure.
Track decisions, commands still running, worker and descendant state,
changed paths and verification limits. Keep secrets, private logs,
wallet data, host credentials and raw conversations outside the record.

## Delegation procedure

1. Reconcile available instructions, the worktree and existing workers.
   Identify scope, restrictions, expected deliverables and evidence.
2. When the host supports subagents, launch at least two independent
   read-only investigators in parallel at the outset of every nontrivial
   prompt. Divide by actual boundaries, including risks, callers,
   compatibility and tests. Collect **all** initial reports before planning
   writes. If workers are unavailable, record the host limit and perform
   separate read-only review passes; never simulate them.
3. Resolve contradictions against the checkout. Define shared interfaces
   and dependency order. Assign each file or component to one writer.
   Give coupled changes a single owner or integrate them in sequence.
4. Distribute substantial implementation. Run independent assignments
   concurrently in successive batches. Use available capacity for
   remaining tasks or independent review. The supervisor continues
   useful nonoverlapping work while waiting for reports.
5. Inspect the files and artifacts behind every report. Integrate
   compatible changes, correct omissions and update evidence. Never
   mutate an active writer's files or share staging areas between workers.
6. Assign reviewers who did not implement the relevant change. Review
   affected callers and documentation together. A regression reopens
   the affected work. Repeat the relevant checks and cross-review.

### Subagent brief checklist

Give every worker the applicable instructions, source objective, scope,
read-only or exclusive write paths, related owners, dependencies, shared
interfaces, acceptance criteria and expected evidence. Require file and
line references, change rationale, observed versus inferred results,
missing checks, blockers and the command, ID and status of each
background job. Exclude credentials, private logs, wallet data and
unrelated user data from briefs and reports.

Workers inherit all restrictions and cannot expand the supervisor's
authority. Permit read-only Git inspection. Forbid changes to the index,
history, branches, tags, submodule state and Git configuration. Only the
supervisor may perform an explicitly authorized Git or remote write.
This includes CI and API equivalents. Never compile or test locally.
Require explicit main-agent approval before creating a descendant.
Each parent must immediately report each descendant's session ID and
status to the main agent and repeat both in its handoff. No parent
may finish while a descendant runs or before it has integrated the
descendant's results. Apply the same rule at every level.

## Failure, blocked, and timeout handling

- Inspect the worker's partial changes and evidence first. Correct an
  ambiguous brief and resume that worker when its context is usable.
  Preserve valid edits. Never restart solely for a clean tree.
- Investigate a timeout. It gives no evidence that the worker stopped.
  Never cancel solely for duration or a self-imposed deadline. Confirm
  a terminal state before reassigning the same files or finishing them
  directly. If resumption fails, use a fresh brief or do the work as
  supervisor and obtain independent review.
- Change strategy after a failed attempt. Resolve every feasible item,
  repeat dependent reviews and document any remaining blocker. Record the
  failure, partial artifacts, current and new owner and blocker in the
  register or session record; notify the parent and main agent. Reassignment
  requires the old worker to be terminal or a user decision when the host
  cannot stop it, and descendant reassignment retains main-agent approval.
  Avoid unbounded retries and unowned work.
- If the host cannot stop an unresponsive worker, preserve partial
  results, record its ID and observable state and ask the user for an
  explicit decision. Continue observing it where possible. If control remains
  unavailable, report only a blocked result identifying the unresolved
  worker and host limit. Never report an empty active set in that case.

## Context compaction and long sessions

A compaction does not end work. Read §9 and the register again. Compare
the branch, history, diff and untracked files with the recorded baseline.
Query existing workers and outstanding commands before replacing them.
Recover their reports and decisions across every nesting level. Restore the
deferred queue in arrival order and resume only the earliest unfinished
prompt. Continue at the last evidenced step. Reconstruct the register from
repository state and session records when file writes are forbidden. Never
recover an expired permission or infer completion from the compacted summary.
Recheck deferred input and use the same final gate.

If the host lacks a feature, use its remaining controls. Missing close
or task-list support does not prevent delegation. If no subagents are
available, state the limitation and conduct separate review passes.
Never simulate workers, acknowledgments, cancellation or validation.

## Mandatory synchronization barrier

Before the supervisor delivers the result, satisfy every applicable gate.

- Query status and wait for every worker and descendant. Confirm
  completion through host state or completion notifications. Require
  parent attestation and inspect the evidence if descendants are hidden.
  An unverifiable descendant blocks completion.
- Collect every report and inspect every changed or generated file.
  Review the entire quiet diff, including untracked files. Check scope,
  compatibility, secrets, profile isolation, failure behavior, document
  accuracy and cleanup. Complete independent review and recheck fixes.
- Account for every process, asynchronous command and authorized remote
  operation. Review output, exit status and artifacts. Respect explicit
  instructions to keep a service running or stop after dispatch without
  monitoring. Cleanup or cancellation must remain authorized.
- Confirm the active set is empty and close finished workers where
  supported. For this gate the active set includes every nonterminal or
  unverified worker, descendant, background command/process and authorized
  remote operation at every nesting level. Finished workers that the host
  cannot close remain recorded by ID and observed state as a reported host
  limit; they are not counted as closed or active-empty without qualification.
  Reconcile tasks, partial work, blockers and evidence. Report host limits
  honestly. Never transfer feasible unfinished work to a later prompt or
  return a final answer while waiting for a worker.

## Maintenance & Continuous Learning

Use [documentation maintenance](../documentation/SKILL.md) whenever the
contract changes. Keep §9, the catalog and this procedure aligned across
hosts. Recheck queue, discovery and closure handling when host capabilities
change. Run `python3 scripts/validate-agent-knowledge.py --scope worktree`
before review, inspect AK004, check the diff and status and verify links
including anchors. Only authorized CI may run regression tests.
