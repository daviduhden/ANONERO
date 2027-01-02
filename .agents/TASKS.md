# ANONERO work register

Use [coordination](skills/agent-coordination/SKILL.md) and [verification](verification.md).
Reconcile each entry against the checkout and live workers before resuming.
Keep resolved rows, including superseded decisions. Never copy secrets, host
credentials, wallet data or raw session transcripts here.

## Scope and evidence

The baseline is `main` at `736da9944b3b97d27cc41b36780cd0fae0214038`.
The original checkout was clean. Paths without a root refer to
`app/src/main/java/dev/uhden/`, matching test packages or resource catalogs.
The owner names are supervisor, android, native and privacy. The latter three
are independent worker slots, without delegated descendants.

| Source | Recovered request and applicable constraints |
| --- | --- |
| A | Continuous development, P0 funds, keys and anonymity before P1 stability, P2 functionality and P3 maintenance. Preserve API 29, both ARM ABIs, Kotlin, C++ and JNI. Preserve Monero, legacy readers, separate profiles, NERO view-only and explicit user approval of irreversible actions. |
| B | Modernize all ANON and NERO flows, navigation, localization, accessibility and privacy. Use US English, Spain Spanish, Russian and simplified Chinese. Keep code and technical writing in US English. |
| C | Continue compatible work in parallel. Do not add SPDX identifiers to headers. Preserve notices and third-party licenses. |
| D | Defensive security program covering Android, storage, lifecycle, funds, JNI, networking, pinned dependencies, distribution and threat model. Preserve existing cryptography. No testing of remote servers. |
| E | Material 3 Expressive, adaptive windows, fold safety, role-aware interaction, synthetic previews, regression coverage and device matrix. Do not restore secrets or replay wallet work on resize. |
| F | Recover unfinished compatible work, maintain this register, reconcile instructions, supervise implementation and independent review, then report evidence in Spanish. |
| G | Reorganize human and agent documentation. Documentation edits only. Preserve current code, dependency versions, workflows, licenses, copyright, upstream materials and published history. |
| H | Continue ANONERO development and stabilization across Android, native, privacy, features, UI, build, CI evidence and docs. Implement justified fixes directly under the existing safety constraints. |

All rows inherit A–H where compatible. For the continuation pass H, code,
resource, test, script and documentation edits are authorized; G's
documentation-only freeze remains historical. Static work only. No local
build, Gradle, native toolchain, tests, devices, emulators, real funds,
Git writes, dispatches, publication, signing, production credentials,
workflow-policy changes or app version change. Existing GitHub history and
official source metadata are read-only. Work stays on `main`. CI and device
evidence require separate authorization. Until then, implemented runtime
behavior remains `AWAITING_VALIDATION` after review. The
[validation guide](../docs/development/validation.md) holds the human
scenario matrix. A successful old run does not cover the current worktree.

## Task records

The acceptance column also defines the next action for an open row. A dash
in dependencies means no prerequisite beyond the shared baseline.

| ID | Source and priority | Owner | Depends on | Objective, scope and constraints | State | Implementation or evidence | Remaining work, acceptance and blockers |
| --- | --- | --- | --- | --- | --- | --- | --- |
| T1 | A B P1 | android | — | Assess navigation, Kotlin, lifecycle, accessibility and CI | COMPLETED | Read-only inventory of routes, payment, state and historical CI issues | Initial report received and incorporated in T4, T5, T10 and T12 |
| T2 | A B P0 | native | — | Assess C++, JNI, Monero, roles, transport and home | COMPLETED | Read-only native, session, product and screen inspection | Findings assigned to T8, T11, T13 and T15 |
| T3 | A B P0 | privacy | — | Inspect profile isolation, PIN, UI privacy, storage and maintenance | COMPLETED | Initial source and guard review, no edits | Findings assigned to T9, T14 and T19 |
| T4 | A D P1 | supervisor | T1 | Restore all six JVM variants without weakening the manual CI gate | AWAITING_VALIDATION | `gradle.properties`, `scripts/tests/test_sync_release_jobs.py`, CI guide. Attempt 1 of Tests 52107321193 had no JVM XML after task selection failed. Static, native, packaging, six lint XML and 82 instrumented cases reviewed for that revision only. | The embedded job synchronization check passed. A future authorized run must produce six sets of XML and preserve subsequent jobs. No such run yet. |
| T5 | B D P0 | android | T1 | Bind Send and Pay to Many to one immutable account and exact intent | AWAITING_VALIDATION | `Send.kt`, `PayToMany.kt`, `PaymentDraft.kt`, payments strings, draft and review tests. Full output validation, explicit sweep, single scanner, unknown-spend recheck under lock, exact draft binding in T33. | Code and regression tests implemented and reviewed statically; authorized CI/device must verify submission/result ownership, stale form, duplicate taps, exact totals and output selection. See T33 and T66. |
| T6 | B E P1 | native | T2 | Recover dashboard, history, transaction and role differences | COMPLETED | Read-only UI inventory informed T8 | Recheck adaptive requirements in T18 and T23 |
| T7 | B E P1 | privacy | T3 | Reconcile settings, lock, locale and onboarding state | COMPLETED | Read-only UI inventory informed T9 and T14 | Recheck responsive requirements in T19 and T25 |
| T8 | B E P1 | native | T6 T10 | Share typed destinations and real balances, history, search, details and sync state | AWAITING_VALIDATION | Home, WalletOverview, Transactions, HistoryRows, HistoryPresentation, TransactionDetail, navigation, route validation, history account-label handling and JVM cases | UI integration implemented and statically reviewed; adaptive layout T23, TalkBack and device verification remain. See T23 and T30. |
| T9 | B D P0 | privacy | T7 T10 | Protect settings, stealth, decoy and wipe actions against stale credentials | AWAITING_VALIDATION | Settings, SettingsComponents, SecureWipe, DecoySettings, LocaleController, PrivacySettings, decoy credential/transport isolation, NodeSettings credential clearing, catalogs and tests | Implemented and statically reviewed; authorized CI and devices must verify rollback, lock, cancellation, explicit confirmation and credential handling in both profiles. |
| T10 | B C E P1 | supervisor | T1 T2 T3 | Unify theme, secure startup, masking and transaction review | AWAITING_VALIDATION | `ui/theme`, MainActivity, AppViewModel, AnonWalletHandler, WalletState, ReviewTransaction, SpendExportFile, localized strings and tests. Fresh-unlock readiness, lock latch, rotation-safe service start and review identity implemented | Statically reviewed; recheck recreation, visibility, startup failure and device UI before finalizing. T22 covers Expressive. |
| T11 | A D P0 | supervisor | T2 T3 | Fail closed on invalid transports, avoid automatic RPC trust and isolate key image consent | BLOCKED | TransportModels, NodeSelectionPolicy, AnonWalletHandler, KeyImageApproval, QRScanner role guards, JNI init/login trust reset and patch 0011. Static wallet.cpp preimage comparison matched 46 hunks. Transport, approval and role tests prepared | Named technical blocker: native wallet2 trust remains wallet-wide and concurrent refresh isolation requires an upstream-compatible native patch plus both-ABI device evidence. Recheck rebind, reset and revocation; do not weaken guards. |
| T12 | B D E P0 | android | T5 | Guide payment requests, subaddresses, QR and authorized exports | AWAITING_VALIDATION | Receive, subaddress screens, QR encoder/view/animation, SpendQRExchange, QrCamera result ordering, UR role guards, Receive retry and clipboard races, receive catalog and JVM cases | Implemented and statically reviewed; CI/devices must check readability, camera delivery, picker identity, cancellation and partial external writes. |
| T13 | A D P0 | supervisor | T2 | Propagate JNI errors and revoke routes without stale sync success | AWAITING_VALIDATION | anonero.cpp, Wallet, WalletManager, WalletState, MoneroHandlerThread, native diagnostics guard, checked `-1` height readbacks, init/login trust reset, retained failed draft disposal and tests | Implemented and statically reviewed; wallet2 internal zero-height ambiguity, native lifetime and both-ABI runtime behavior still need authorized CI/device evidence. |
| T14 | B D E P0 | privacy | T9 | Secure onboarding, PIN entry, restore and secret export | AWAITING_VALIDATION | OnboardingGraph, forms, PinPad, LockScreen, SeedSettings, RestorePreview PIN isolation/legacy credential retention, all onboarding/PIN/seed strings in four catalogs and tests | Resources complete and guards pass statically; authorized CI and device/accessibility checks remain. |
| T15 | B D E P0 | native | T8 T11 T17 | Explain provider, destination, proxy, LWS and sync separately | AWAITING_VALIDATION | Four network editors, NetworkEditorState, route validation in WalletOverview, 24 translated labels and JVM cases. Explicit route, LWS repair and deletion confirmation. | Statically reviewed; require explicit LWS repair/consent, CI and provider loss matrix. |
| T16 | A B D P0 | supervisor | T5 T10 | Bind account/output actions to displayed owner and preserve atomic totals | AWAITING_VALIDATION | WalletState now verifies account/label rollback readback, binds address-label updates to the captured WalletAccount owner and faults/closes the session if an unsaved mutation cannot be discarded safely. | Implemented and statically reviewed; authorized CI/device validation of failed store, rollback and owner transitions remains. |
| T17 | A D P0 | supervisor | T11 | Separate LWS editor defaults from authorization | AWAITING_VALIDATION | LwsConfig single-snapshot reads, explicit consent, and per-profile repair marker persisted on failed write/compensation and rejected across restart; cleanup clears marker and LwsPersistenceTest covers restart state. | Implemented and statically reviewed; device verification of storage-failure behavior remains. |
| T18 | D E F P0 | native | T15 | Independently inspect route, native and LWS boundaries, Home and adaptive navigation | COMPLETED | Read-only comparison of wallet2 trust, native LWS, routing, auto-selection and adaptive limits. | Carry wallet-global trust into T11, same-mode endpoint changes into T38 and route checks into T29. |
| T19 | D E F P0 | privacy | T14 | Inspect storage, authentication, Android IPC, secrets, lifecycle and adaptive settings | COMPLETED | Storage, authentication, lock, no-wallet lock, teardown and secret-state findings informed T36, T40, T61 and T64; typed wrapped-secret handling and lifecycle fixes implemented in T64/T10/T9 | Adaptive settings remain T25; runtime evidence remains T30. |
| T20 | D E F P0 | android | T12 | Inspect funds, JNI, role isolation, dependency and distribution risks, adaptive payment UI | COMPLETED | Read-only after T12 | P0 findings assigned to T11, T31, T32 and T33. Pane changes assigned to T24. |
| T21 | C F P1 | supervisor | T1 T2 T3 | Maintain persistent task register and coordination rules | COMPLETED | Persistent TASKS register, AGENTS, skill catalog and coordination procedure reconciled with previous scopes. T43 checked assignment, recovery and closure. | Continue recording recoverable tasks. No prior permission carries over. |
| T22 | B E P1 | supervisor | T10 T18 T19 T20 | Confirm Android APIs and define common adaptive, motion and hinge policy | PENDING | BOM 2026.12.00 supplies Material 3 1.5.0; official Adaptive API still needs verified catalog selection. No adaptive artifact added. | Add the reviewed adaptive artifact/dependency only with verified compatibility and tests; keep static-only evidence until CI authorization. |
| T23 | B E P1 | native | T8 T18 T22 | Integrate adaptive navigation and list-detail history | PENDING | Home and typed destination ownership established | One controller, account-bound selection, no secret saved state, phone bar, rails and meaningful wide layout |
| T24 | B E P1 | android | T5 T12 T20 T22 | Adapt payment editor, receive, QR and exchange panes | PENDING | Ownership established, await shared contract | Preserve operation identity, exact amounts and QR geometry across pane changes |
| T25 | B E P1 | privacy | T9 T14 T19 T22 | Adapt settings and credential flows for larger and short windows | PENDING | Ownership established, await shared contract | Keep explicit choices, no extra sensitive data. Test font scaling and keyboard navigation |
| T26 | A D P1 | supervisor | T2 | Review pinned inputs, supply chain, advisories, workflows and unnecessary dependencies | PENDING | Monero tag/gitlink and LWS tag/wire pin match. Unused Haze and Sonner dependencies removed. OpenSSL remains 3.5.9 while 3.5.10 digest/patch context was checked | Recheck official advisories and update pinned native inputs only with verified patch/ABI/build evidence. |
| T27 | B D P0 | supervisor | T13 T17 T19 T20 | Finish IPC, logging, backup, message signing and remaining critical boundary corrections | PENDING | Manifest and sensitive entry points inventoried; backup, secret-state, lifecycle and UI privacy fixes implemented in T31/T64/T10/T12 | Continue IPC/logging/message-signing review and synthetic cases; validate on devices without weakening boundaries. |
| T28 | A B D E F P2 | supervisor | T4–T27 | Synchronize human and agent documentation, threat model and acceptance matrix | COMPLETED | Public guidance now separates published and development controls. Mapped developer and agent checks to the owning references and the known source limitations. See T34–T63. | Revisit affected documentation after changes to code or evidence. Current dynamic verification remains T30. |
| T29 | A B D E F P0 | supervisor | T4–T28 | Integrate and independently review changes, regressions, translations, documentation and guards | AWAITING_VALIDATION | Build blockers T14/T31/T56 and P0 fixes T16/T17/T33/T64/T65/T66 integrated with independent review; remaining release prep, startup/restore fixes and static checks pass. | T11 native trust remains a documented limitation; authorized CI/device evidence (T30) and release verification remain. |
| T30 | A B D E F P1 | supervisor | T29 | Record runtime, native and visual evidence for current changes | COMPLETED | Release 2.5.1 (code 14) is published from `3b76ada44d02fff303f60d263dcd985e35ee4b94` with annotated signed tag `v2.5.1` (`da64fd894c1d8d588c580b42eaeac3934687747b`). Tests run `52775080948` passed on the exact tag commit; Release run `52785891658` passed all six JVM and lint variants, native build, assembly, 48 API 35 instrumented cases per app, isolated signing with both existing certificates, private draft staging, and asset verification. Public Verify run `52802743005` passed checksums, detached signature, signatures, certificates, manifests, aliases and native libraries. The release has 12 assets (10 APKs, `SHA256SUMS`, `SHA256SUMS.asc`). Tag `v2.5.0` remains at `1b16b12` and was never published as a release. | Manual physical-device checks for GrapheneOS/external providers and remaining T11 native trust isolation stay separate from this release evidence. |
| T31 | A D P0 | android | T20 | Align backup writer and reader bounds and bind picker to the reviewed artifact | AWAITING_VALIDATION | BackupHelper, BackupArchive bounded install, EncryptUtil, ExportBackUp artifact binding/busy handling, backup strings, restored-node validation and tests | Implemented and statically reviewed; review bounds, stalled reads, retained custody, old formats and stale callbacks on CI/device. |
| T32 | A D P0 | supervisor, privacy, android | T14 T17 T31 | Prevent a new wallet from inheriting endpoint consent | AWAITING_VALIDATION | ProfileKeyIsolationTest and WalletProfileStore.resetEndpointConsent clear LWS, node and stale DECOY transport keys with compensating rollback after empty-target checks; decoy completeness requires all credential markers. MAIN onboarding keeps its interactive node fields. | Implemented and statically reviewed; verify saved MAIN node against the interactive choice and revocation behavior on device/CI. |
| T33 | A B D P0 | supervisor | T5 T10 T20 | Bind review to process-local native draft identity and exact input | AWAITING_VALIDATION | HomeRoutes/ReviewRequest capture draft kind, exact pending/unsigned wrapper, single amount and request fields; ReviewTransaction, Send, PayToMany, Transactions, QR role guards and tests updated. Review request clears on lock. | Implemented and independently reviewed; authorized CI/device must check replacement before/after lookup, stale QR/file callbacks, wrong-role imports and output/key-image direction. |
| T34 | G P0 | native | T15 | Read network, native, privacy and architecture docs against implementation | COMPLETED | T18 and T34 source review found differences in trust, restart, backup and route checks. | T38 owns corrections and release boundaries. |
| T35 | G P1 | android | T20 | Inspect user payment, backup, QR, build and release guides | COMPLETED | Tagged wallet, payment, exchange, build and release inspection. Amount edits on v2.4.0 can leave sweep enabled. Structured review can be actionable while masked. | T39 covers published cautions. T37 covers CI, versions and limitations. |
| T36 | G P1 | privacy | T14 | Inspect first run, privacy, developer and agent guidance | COMPLETED | T36 found no reachable manual lock control. Explicit lock and expiry have different clipboard behavior. Verified inbound anchors. | T40 corrects guide steps, T37 aligns threat model and agent rules. |
| T37 | G P1 | supervisor | T34 T35 T36 | Reorganize public documentation, architecture, development, release and operating instructions | COMPLETED | Preserved parser and package references, added Compose design and task ownership, integrated technical corrections. Audited 60 Markdown pages, 33 public and 27 operating guides. | T41–T43 and T58–T63 reviewed this work. T57 owns the final checks. |
| T38 | G P0 | native | T34 | Align user network and LWS guides, architecture, patch notes and related skills | COMPLETED | Eight documents covering full RPC, light-wallet modes, providers, patches, external-libs and networking skills. Worker checked 101 relative links, headings, tables and whitespace. | Integrated and cross-reviewed in T41, T51, T54 and T58. Limits documented. Runtime evidence remains T30. |
| T39 | G P0 | android | T35 | Update payments, backups, offline signing and related skills | COMPLETED | Three release guides, monero-wallet and cryptographic-security skills. Worker checked 41 links, source labels, retry, sweep and legacy endpoint behavior. | Integrated and checked by T42, T47 and T59 against tagged steps and current source. No payment or restore performed. |
| T40 | G P1 | privacy | T36 | Revise user entry, setup, privacy, troubleshooting, features and matching skills | COMPLETED | Five user guides and wallet-privacy and android-kotlin skills. Worker checked 141 inbound/outbound links, tagged screens, restore and wipe behavior. | Integrated and checked by T42, T52, T58 and T59. Published actions and release-specific warnings separated. |
| T41 | G P0 | android | T37 T38 T39 T40 T44 T45 T46 | Independently review network, LWS, JNI, agent safety and threat-model guidance | COMPLETED | Read-only review of 14 files and 245 local targets including 82 fragments. Supervisor traced request ordering, asynchronous Tor stop, cleared proxies, QR-only exchange input and repeated LWS requests. | Technical corrections integrated. T58 rechecks route and consent wording. |
| T42 | G P0 | native | T37 T38 T39 T40 T44 T45 T46 | Independently review payments, backup, exchange, Android, privacy and build references | COMPLETED | Read-only review of 23 files and 425 local targets. Rechecked 2.4.0 eight-place history and output selection, legacy restore order and ELF job. | Supervisor integrated the payment, backup and build clarifications. See T59 and T60. |
| T43 | G P1 | privacy | T37 T38 T39 T40 T44 T45 T46 | Independently review agent coordination, signing procedures, public navigation and version evidence | COMPLETED | Independent audience graph, 1,021 links at review time, 15 discovered skills, five local tags and both signer records. Reconciled concurrency, partial reruns, updates and AK004. | Supervisor incorporated findings. Recheck final revision in T57–T60. |
| T44 | G P0 | native | T38 | Reconcile JNI architecture, native scope and procedure | COMPLETED | Native scope, JNI skill and technical boundary align lifetime, errors, close and trust. Worker reviewed 144 references across T38 and T44. | T41, T50 and T54 checked ownership and error contracts. T13 and T33 record code risks. |
| T45 | G P1 | privacy | T40 | Reconcile Android, Compose and localization procedures | COMPLETED | Android scoped instructions, Jetpack Compose and localization skills. Worker checked 61 references and 31 prior headings. Confirmed 29 resource identifiers absent in four catalogs. | T42 and T52 reviewed the source and lifecycle guidance. Missing resources remain in T56. |
| T46 | G P1 | android | T39 | Review release and CI procedures, signing and security references | COMPLETED | Signing and GitHub security guides, workflow instructions and two procedures. Worker matched both signers, 28 jobs, 78 pinned action references and 148 links across T39 and T46. | T43, T49 and T60 independently examined evidence and gates. No workflow or protection changed. |
| T47 | G P0 | privacy | T39 T45 | Independent check of payments, backups, exchange, Android design and threat model | COMPLETED | Read-only review reported tagged review, backup, transfer, PIN and address issues. 198 local targets checked. Supervisor applied the findings in T37. | See the source-only discrepancies below and final T42. |
| T48 | G P1 | native | T44 | Inspect source comments, release and legal pointers, packaged and script-consumed documentation | COMPLETED | Compared original and packaged notices, scripts, five stable tags, template inputs and API comments. Found prior public inventory and source wording issues. | Preserve readers, reconcile the publication record, record source-only issues under G. |
| T49 | G P1 | android | T46 | Compare developer commands, variants, pins and evidence with scripts and CI | COMPLETED | Verified workflow tasks, Android versus Linux archives, SDK, patch sequencing, camera and report limitations. Reviewed 200 local references. | T37 integrated scope and command corrections, T42 and T60 checked build boundaries. |
| T50 | G A D P0 | native | T18 T48 | Map the static network findings to actual policy and code | COMPLETED | Traced eight boundary diagnostics to code and reviewed native trust, QR, session and draft identity. See static findings. | T11, T13, T17, T32 and T33 retain the runtime/implementation follow-up. |
| T51 | G P0 | privacy | T38 T47 | Independent cross-check of networking, LWS and privacy user instructions | COMPLETED | Confirmed LWS reuse and setup order at 2.4.0, startup and consent dependencies, 232 links reviewed. | T37 integrated warnings and T41 and T58 reviewed them. |
| T52 | G P1 | android | T49 | Check UI and lifecycle claims, current source versus released behavior | COMPLETED | Identified lock and startup limits, cold state, history fields, QR copy behavior and 29 missing IDs. Supervisor integrated the source-specific guide changes. | T42 rechecks the affected topics. T14 and T31 remain blocked for code. |
| T53 | G P1 | native | T50 | Check internal rules, skills, evidence and validator contract | COMPLETED | Rechecked descendant barrier, user approval and register ownership. Supervisor also clarified static and comment-only scope. | T43 reviewed the integrated wording. |
| T54 | G P0 | privacy | T51 | Check technical guides, patches, JNI and wallet roles | COMPLETED | Read-only. Checked patch scope, notices, callback and unsigned replacement behavior and 210 local references. Supervisor integrated precision corrections. | See T41, T42 and T55 for follow-up. |
| T55 | G A P2 | supervisor | T47 T48 T54 | Reconcile source documentation with actual contracts | PENDING | Source and manifest comments inventoried; key Wallet/JNI/network/review comments updated with the continuation changes | Remaining comment audit for Older source notes and manifest wording; preserve original notices. |
| T56 | F G P1 | supervisor | T14 T31 T50 | Resolve resource and guard discrepancies in the partial source snapshot | AWAITING_VALIDATION | All 29 missing IDs, extra onboarding/backup/Pay-to-Many/QR role strings, 4 locales and `wipe-progress` allowlist fixed. Eight anonymity guards reconciled and pass; ruff/format, diff-check and i18n pass; helper regression tests added. | Statically verified; guard mutation coverage and full CI/device validation remain. |
| T57 | G P1 | supervisor | T47 T48 T49 T50 T51 T52 T53 T54 | Verify revision scope, product safety, document discovery, paths and retained evidence | COMPLETED | T41–T43 and T58–T63 reviewed and integrated. Checked credential dispatch, history precision, profile selection, partial reruns, artifact producers and 17 linked run attempts. See final record below. | All three workers reported completion with no descendants or processes. No runtime verdict. T55, T56 and T64–T66 preserve the scope exclusions. |
| T58 | G P0 | privacy | T41 T43 | Verify the revised route, authorization and profile warnings | COMPLETED | Read-only comparison of six pages with both revisions. Supervisor isolated online proxy rollback from offline startup and qualified reuse of a saved approval. | See the network guide and threat model. Runtime loss and rollback remain T30. |
| T59 | G P0 | android | T42 | Recheck payment precision, selected inputs and credential prompting | COMPLETED | Compared six pages with both revisions. Supervisor confirmed v2.4.0 rounds available balances, account and address totals and individual outputs. Integrated Coin Control warnings. | See the payments guide. Current UI precision remains subject to T30. |
| T60 | G P1 | native | T42 T43 | Check manual CI permissions, controls and archive versus APK evidence | COMPLETED | Checked 216 links and controls in seven documents. Supervisor narrowed producer_attempt to Release downloads and separated historical tag protection from version and target checks. | See the release invariants. No live protection or signing checks performed. |
| T61 | G P0 | android | T57 T59 | Recheck the new migration timeline and skill against recovery code | COMPLETED | Read-only. Verified PIN and ZIP contracts and identified wrong-type handling and post-commit cleanup as distinct failure states. Supervisor rechecked code and updated the threat model. | See T64 for unresolved recovery behavior and the device validation matrix. |
| T62 | G P1 | privacy | T57 T60 | Check evidence and reference revisions for the final integration | COMPLETED | Read-only. Rechecked history and gate wording. Verified that sync-release-test-jobs.py requires a mode. Supervisor corrected the static procedure. | Keep --check for inspection. Only --write regenerates the embedded jobs. |
| T63 | G P0 | native | T57 T58 | Check the new JNI call map and developer state guidance | COMPLETED | Read-only. Matched the new JNI mapping to Kotlin and C++ and checked state observers. Supervisor separated sweeping and batch IDs, qualified screen lifecycle and retained native daemon state. | See T65 and the network validation matrix for the remaining runtime evidence. |
| T64 | A D P0 | supervisor | T19 T61 | Preserve recovery under malformed device-key references and interrupted cleanup | AWAITING_VALIDATION | KeyStoreHelper/WalletKey typed `ABSENT/PRESENT/CORRUPT` states, WalletKey snapshot restore only for absent, BackupHelper corrupt fail-closed classification, migration documentation and tests | Implemented and independently reviewed; require controlled CI/device recovery evidence for corrupt, wrong-typed, empty and interrupted migration states. |
| T65 | A D P0 | supervisor | T11 T13 T63 | Verify offline isolation after a prior RPC session | AWAITING_VALIDATION | WalletManager.setDaemon(null) clears Kotlin fields and nonblockingly clears native manager RPC/DNS authorization; manager exports require plaintext clearnet RPC authorization, revoked on lock/fault/revoke/close/wipe/reset. Native handle test and policy test added. | Runtime traffic validation remains mandatory: confirm no contact with the former operator on either ABI; the native manager's internal address is intentionally not rewritten by revocation. |
| T66 | B D E P0 | android | T5 T16 T59 | Make the scope of manually chosen outputs clear when opening Pay to many | AWAITING_VALIDATION | Send shows an explicit confirmation when a manually chosen output selection would not be carried into Pay to Many; only confirmation navigates and Send route token is dropped. Localized copy and tests added. | Implemented and independently reviewed; check both roles, all locales, Back/cancel and wallet2 automatic-input semantics on CI/device. |
| T67 | Issue #3 P0 | supervisor | T29 T30 | Fix the background unlock screen freezing after app switch | COMPLETED | Static root-cause trace and history audit found `MainActivity`'s overlay wrapped `LockScreen` in an ancestor consuming every `PointerEventPass.Final` change, canceling descendant `combinedClickable` taps whenever a touch emitted movement. Fix moves the full-screen pointer guard behind the unlock surface as a sibling in `1eb3bbf`; `LockOverlayTest` covers isolated jittered-touch keypad input plus blocked gaps with and without an unlock pointer target. Docs, CHANGELOG and release notes updated in `7a53b0a`; release compile fixes and Kotlin warnings resolved in `8ac8304` and `f27140d`; both flavors passed in Tests run `52749941784` and issue #3 was closed. | Keep manual app-switch/jittered-touch device validation in the validation plan as residual evidence. Tag object `5a698245abe3d1e0fab1796e88485d5bc00994e3` (`v2.5.0`) already points at pre-fix `1b16b12c49e5980be5f9f165c3684fa79795b035`; Superseded by the published v2.5.1 release (`3b76ada44d02fff303f60d263dcd985e35ee4b94`). The v2.5.0 tag remains unpublished and must not be reused or moved. |
| T69 | Visual identity P1 | supervisor | T67 | Modernize ANONERO/ANON/NERO branding and Android visual assets | AWAITING_VALIDATION | Added `branding/` SVG/PNG masters, guidelines, provenance, palette/type assets, adaptive/splash/notification vectors, theme tokens (`WalletColors`, all typography roles, shapes, layout, motion), `BrandMark`, README banner, brand skill and AGENTS references; removed duplicate/dead assets. Static linters and XML checks pass; no runtime rendering verified. | Authorized CI/device verification of launcher masks, themed/monochrome icons, splash, notifications, contrast, TalkBack and large fonts. |
| T68 | Issue #3 audit P1 | privacy | T67 | Follow up lock-state regressions found by the equivalent-defect audit | COMPLETED | No-wallet lock now clears focus/IME, removes onboarding routes/dialogs/local fields, clears ViewModel/route state, and returns to Welcome; RUNNING CREATE provisioning retains only the passphrase needed for seed display and clears it on failure/restore. RestorePreview cancels/disposes with locked routes, clears payload/credentials, and rechecks lock before navigation. NodeSetup/RestoreNode are lock-gated, PinSetup clears both entries, and corrupt PIN throttle values quarantine for five minutes before a counted attempt. Added `OnboardingLockTest` and updated `PinThrottleClockTest`; docs and skills updated. Release 2.5.1 run `52785891658` passed JVM, lint, native and 48 instrumented cases per app including both new lock tests. | Physical-device interaction checks remain in the validation plan. |

| T70 | Release P0 | supervisor | T29 T30 T69 | Prepare, validate and publish ANONERO 2.5.2 | COMPLETED | Version 2.5.2 (code 15) committed at `90cd32649aeaf8aeff4d1835cd92b190cee3b7d8`; annotated signed tag `v2.5.2` object `aac45535b511a256dc51f803e33ee44ead135b5c`. Tests run `52820771542` passed; Release run `52831625394` attempt 1 passed all tests, both signers, prepare and draft staging. Draft ID `504720023` was published 2026-12-31 with 12 assets after adding owner-signed `SHA256SUMS.asc` (`790554a96595a803b321472894fd0bbdd32a085ebd3da43e5691e5af49119741`) to the verified 11-asset draft. Public Verify run `52873799852` attempt 1 passed checksums, signatures, certificates, manifests, aliases and native libraries. Latest stable release is ANONERO 2.5.2. | Resolve the third-party licensing and notice inventory gaps recorded in `branding/licenses/provenance.md` and `docs/development/validation.md#distribution-decision` before the next release; the repository owner explicitly directed publication with those gaps known. Keep tag `v2.5.2` immutable and do not reuse code 15. |
| T71 | CodeQL P0 | supervisor | T29 T70 | Restore CodeQL Java/Kotlin coverage without replacing default setup | COMPLETED | Read-only trace matched failure runs 50505158452 and 50507717872 (missing `testClasses`) and 50577194703 (Kotlin 2.5.0 rejected by CodeQL 2.27.7, which supports versions below 2.4.30). Pinned Kotlin 2.4.21 in the catalog and root buildscript, added scoped Dependabot holds for Kotlin version updates without suppressing security updates, updated dependency/security docs and the GitHub Actions skill, and added a CI-only regression guard in `scripts/tests/test_sync_release_jobs.py`. Static checks and independent read-only review passed; review corrections closed patch-update, coordinate and re-enable timing gaps. Validation run 53275805385 accepted Kotlin 2.4.21 but matched the root Android marker and ran `assemble`; commit `49a68de843d2fc958aaf6bc530cc343f22677045` split the root AGP coordinate so autobuild ran `testClasses`. CodeQL validation run 53277359686 succeeded for `actions`, `c-cpp`, `java-kotlin` and `python` at that commit; default setup readback at 2027-01-02T09:27:43Z reports all four languages enabled. Tests run 53275843473 at `bd93011` passed the JVM unit, localization and static checks; later jobs continued separately. | Keep default setup active and avoid adding an advanced CodeQL workflow. Review the six open `java-kotlin` findings under T72 without dismissing them. |

| T72 | CodeQL P0 | supervisor | T71 | Review the Java/Kotlin findings surfaced by the restored CodeQL scan | PENDING | Code scanning reports open findings for legacy cryptographic formats and archive extraction validation in `EncryptUtil.kt`, `KeyStoreHelper.kt` and `BackupArchive.kt`. Details remain in GitHub code scanning; no alert was dismissed. | Inspect each finding against the legacy backup and wrapped-secret compatibility requirements, fix the cause where safe, or record an explicit owner-approved compatibility exception without weakening formats or dismissing alerts. |

## Decisions and handoffs

The continuation pass H supersedes G's documentation-only restriction for
this worktree while retaining static-only, no-Git-write, no-CI-dispatch,
no-signing, no-publication and no-version-change limits. Preserve earlier
edits and historical records. T23–T25 adaptive work still did not begin.
See the H recovery section below for the implemented changes, review
state, unresolved runtime evidence and next priorities. No previous
approval carries into a future prompt or remote operation.

## Pre-edit safety record for documentation

Incorrect instructions can expose view keys, reveal linked profiles,
cause a payment of the wrong amount or strand a recovery copy. Trace
published steps to the release tag. Keep source-only behavior separate.
Check offline custody, profile, endpoint, transport, key exchange, output
ownership and backup limits with independent readers. Preserve evidence
and links, including script-parsed content. Correct wording within its
owning page if a claim cannot be supported. Leave prior source edits
intact. Static review cannot validate live routing or wallet recovery.

## Document inventory and ownership

Classify by the primary reader. Keep an overlapping topic in its
existing owner and link to it from the other audiences.

| Class | Files and disposition |
| --- | --- |
| 1. User help | Root `README.md`, `docs/README.md` and the ten `docs/user/` pages. Keep the two entry points and task-oriented procedures. The installer uses the public certificate section in `docs/android-release-signing.md`. |
| 2. Contributor and maintainer guides | `CONTRIBUTING.md`, `CODE_OF_CONDUCT.md`, `.github/SECURITY.md`, `docs/build-and-release.md`, signing and `docs/development/`. Preserve policy discovery, the issue contact in `.github/ISSUE_TEMPLATE/config.yml` and the human right to build locally. |
| 3. Technical reference | `docs/architecture/`, including the new design page, `docs/security/threat-model.md`, `docs/reference/terminology.md`, `external-libs/patches/README.md` and adjacent code comments. Keep the dependency table, route matrix, native contracts, backup table and signed package pins in their owning documents. |
| 4. Operations | Root and four scoped AGENTS files, the operating guides in `.agents/`, this register, the [catalog](SKILLS.md) and its discoverable procedures (16 skills including branding). Preserve paths, frontmatter and maintenance headings. |
| 5. Historical evidence | `CHANGELOG.md`, `docs/reference/release-history.md` and version-bound `.github/release-notes.md`. Clarify catalog trust and the older draft inventory. Preserve the published notes, original attribution, notices, license texts, shipped credits and upstream documentation. |
| 6. Obsolete or overlapping guidance | Consolidate local build and CI diagnosis separately. Replace conflicting profile, trust, lock, QR and restore descriptions in place. Move execution limits and unresolved work to the operating documents. No historical or upstream file required deletion. |

## Static findings and recovery order

The previous snapshot was not ready for distribution. The nested Monero
checkout remains uninitialized: the gitlink and patch text can be
inspected, but a full native link and device results are missing. No
existing run validates this worktree. The continuation pass H resolved
the build blockers and several P0/P1 defects statically, but runtime
evidence remains absent.

### T14, T31 and T56 — resolved build blockers

The 29 missing IDs from the earlier snapshot were added across all four
catalogs, together with `seed_passphrase_prompt`, Pay-to-Many selection
copy and the QR role-mismatch message. `SecureWipe`'s `wipe-progress`
animation label is an explicit non-UI allowlist entry. `git diff --check`,
`ruff check`, `ruff format --check` and Python compilation now pass.
`python3 scripts/check-i18n.py` passes with all locales and product
labels.

### T50 and T56 — reconciled boundary guards

`scripts/check-anonymity-boundaries.py` now asserts the current stronger
invariants instead of obsolete source shapes and exits 0:

- Backup export keeps its captured MAIN owner through `BackupArchive.copyEntry`,
  typed `WalletKey.state` classification, size checks and private publication.
- LWS consent and reapply verify both editor/session snapshots and full init/login
  ordering before enabling the connector.
- LWS reads use one `prefs.all` snapshot with wrong-type and incomplete-record
  rejection; only usable records authorize a session.
- Onboarding uses profile-scoped node keys, TLS parsing and `OnboardingError`.
- Restored nodes stay optional untrusted candidates with per-record network
  validation and cleared endpoint consent; no automatic activation is restored.
- Backup export opens the validated source with `NOFOLLOW_LINKS` before the
  provider destination and reports partial saves.
- Shared `PinPad` owns accessible errors, backspace and long-press clear for both
  PIN setup and lock screens.

### P0/P1 follow-up beyond the guards

- T11. Native wallet2 trust remains wallet-wide; concurrent refresh isolation
  still requires an upstream-compatible native patch and both-ABI evidence.
  Native init/login reset trust/offline on failure, and QR direction is now
  enforced in Kotlin, but the native trust window remains unresolved.
- T16/T17. Account add/select/label rollback is now verified with owner-bound
  address labels and fail-closed session closure on unsafe unsaved mutation.
  Failed LWS writes persist a per-profile repair marker and loadForSession
  rejects it across restart. Both require CI/device evidence before claiming
  runtime durability.
- Release-preparation fixes: recoverable node/provider/LWS startup failures
  settle the wallet offline without locking out Settings or Secure Wipe, and
  backup restore reloads the cleared transport preferences before node setup.
- T13/T65. Checked height wrappers distinguish JNI failure (`-1`) from zero,
  and manager RPC/DNS authorization is restricted to plaintext clearnet RPC
  and revoked on lock/route/close/reset. Wallet2 internal zero-height
  ambiguity and former-endpoint traffic still require runtime tests on both ABIs.
- T33/T64/T66. Draft identity/role binding, typed wrapped-secret states,
  QR import direction, legacy PIN-back credential retention and explicit
  Pay-to-Many transition are implemented with regression tests; authorized
  CI/device evidence is still required.

### T55 — remaining source comment review

| Source | Check before correcting further comments |
| --- | --- |
| `model/UnsignedTransaction.kt`, `app/src/main/cpp/anonero.cpp` | Direct unsigned disposal through JNI, fixed JVM exceptions, empty message rejection and key-image-only re-entry guard. |
| `model/WalletListener.kt`, `ui/home/spend/ReviewTransaction.kt` | Native no-op callbacks and nonblank raw confirmation when structured parsing fails. |
| `ui/MainActivity.kt`, `ui/home/LockScreen.kt`, `ui/viewmodels/AppViewModel.kt` | Guarded lock/close, verified callback, fresh-unlock navigation and current Koin owner. |
| `util/WalletProfiles.kt`, `util/PinHash.kt`, `util/PrivacySettings.kt` | Unequal work for legacy, malformed or missing credentials and non-atomic clipboard clearing. |
| `app/src/main/AndroidManifest.xml` | Portrait request versus independently established device coverage. |

### Historical CI evidence

Read-only run and artifact inspection. Tests attempt 1 of
[52107321193](https://github.com/daviduhden/ANONERO/actions/runs/52107321193/attempts/1)
at `9614c13dc4eac46c1e18550c6bc9fa7990336475` failed JVM task selection.
There was no JVM XML. Six lint reports and 82 instrumented cases
were inspected separately. Earlier debug-only Tests
[51982923878](https://github.com/daviduhden/ANONERO/actions/runs/51982923878)
covered the 2.4.0 tag. The expanded JVM suite needs separate evidence.
Check the [failure guide](../docs/development/ci.md) before attributing
older device failures or canceled runs to the current source.

## Documentation handoff

The documentation assignment changed 56 tracked Markdown files and
added this register and `docs/architecture/design-system.md`. It
retained the original paths for GitHub discovery, links, packaged
credits, upstream attributions and release parsing. Public material
links to product and contributor guidance. Operational instructions
and this register remain outside that navigation.

- Android reviewed and revised payments, backups, signing, exchange,
  CI and release controls. Native covered network, LWS, JNI and patch
  provenance. Privacy covered onboarding, profiles, troubleshooting,
  Android, Compose and localization. The supervisor integrated their
  work and owned the entry points, supporting references, threat model,
  validation, history and coordination. See the task IDs for independent
  review coverage and corrections.
- Both the Markdown source scan and Pandoc's GitHub Flavored Markdown
  reader resolved 1,110 local references, including 396 fragments.
  The public entry reaches 33 pages. The agent entry reaches all 60.
  Each of the 16 skills has parseable frontmatter, a catalog entry
  and a maintenance section. Shell syntax was inspected without
  running the 39 examples. Mermaid source was reviewed without
  rendering. No claim is made about every external URL.
- Worktree knowledge validation had no errors. AK004 flagged 21 files
  for relevance review. The changes cover actual subsystem behavior,
  authorization, continuity, discovery, failure paths and validation.
  This inspection leaves the human review warning visible.
- Static JNI, native diagnostic, cancellation and release job sync
  checks passed. YAML lint, actionlint and offline zizmor reported
  no findings. Zizmor warned about YAML anchors. No workflow ran for
  these changes. The separate localization, boundary and whitespace
  findings above remain unresolved in the earlier code snapshot.
- All 370 non-Markdown entries matched the scope-change snapshot,
  including earlier work. No Git staging, history change, tag,
  dispatch, production credential operation or distribution occurred.
  The host reports the three workers completed and provides no
  separate close control.

When recovering this work, check the actual branch, diff and scope
first. Previous permission never carries forward. The continuation pass
H implemented the build fixes, draft binding, typed secret states,
manager authorization, fresh-unlock/lock/teardown hardening, UI/privacy
fixes and documentation updates recorded above. Next priorities are:
T11 native trust isolation, T16 atomic rollback/readback, T17 durable
LWS failed-write repair, T22–T25 adaptive/Expressive UI, T26 verified
native dependency updates, and authorized CI/device evidence (T30) for
every `AWAITING_VALIDATION` row. Obtain explicit authorization for any
dynamic validation, dispatch, commit, push or publication.

## Continuation pass H — implementation and review record

H superseded G's documentation-only freeze while retaining static-only
limits for local work. The separate release-preparation task for 2.5.0
authorizes the exact commits, push, tag, manual workflows, signing and
publication required for that release.

- Reconnaissance used seven read-only workers covering Android, native/JNI,
  privacy/network, ANON/NERO features, UI/accessibility, build/CI and docs.
  Implementation was split across five writers with disjoint files; two
  separate read-only reviewers cross-checked native/lifecycle and
  backup/review/UI changes. All initial and review workers completed.
- Build/localization: added all missing strings and new Pay-to-Many/QR
  role/seed-prompt messages in four catalogs; fixed the i18n allowlist,
  Python whitespace/ruff issues and removed unused Haze/Sonner dependencies.
  `check-i18n.py` (591 strings), `check-anonymity-boundaries.py`,
  `check-jni-contract.py` (131 Kotlin symbols, 134 native exports, 3 known
  orphans), `check-native-diagnostics.py`, `check-kotlin-cancellation.py`,
  `sync-release-test-jobs.py --check`, Python compile, ruff check/format,
  shell `bash -n`, and `git diff --check` pass. No build/test/device run was
  performed locally.
- Security/recovery: typed wrapped-secret states, corrupt fail-closed backup
  and snapshot handling, bounded backup install, per-record restored-node
  validation, exact process-only draft identity/kind/amount binding and
  clearing, QR role direction, explicit Pay-to-Many transition, fresh-unlock
  readiness and no-wallet lock latch, teardown lock order, rotation-safe
  notification start, decoy transport/credential isolation, receive/clipboard
  race fixes, NodeSettings credential clearing, manager RPC/DNS plaintext
  authorization/revocation, checked `-1` height readbacks, init/login trust
  reset and retained failed draft disposals.
- UI/accessibility: camera result delivery before dismissal, exclusive restore
  PIN flow with legacy credential retention, confirm-button contrast, blocked
  Back/dismissal during export writes, validated transport summary, role-aware
  Sign/Verify feedback/live regions, Coins status visibility and account
  labels in history.
- Independent review findings integrated in H: concurrent lock during
  `exitBackgroundSync`, stale no-wallet overlay dismissal, manager
  authorization scoped to plaintext clearnet RPC (excluding LWS) and revoked
  on route/close/lock/reset, fresh-unlock navigation past cold-start
  `LockScreenRoute`, `resetEndpointConsent` rollback, QR import role guards,
  legacy passphrase retention on PIN Back, and Send route-token cleanup when
  entering Pay to Many. Follow-up rechecks found and corrected the remaining
  TOCTOU in exit transition, LWS manager authorization, short-circuited
  revocation and absent-route navigation; final recheck confirmed all
  findings resolved statically.
- Residual static debt: `ktlint` reports style-only findings (no parse
  errors) across the pre-existing worktree; it is not enforced by CI and was
  not autoformatted to avoid perturbing reviewed guard markers. Native
  wallet-wide trust, adaptive Expressive work and runtime CI/device evidence
  remain open below; durable LWS repair and account rollback were completed
  during release preparation and now await CI/device evidence.
- Tests were written for the new state machines and helpers; they remain
  uncompiled/unrun locally (`AWAITING_VALIDATION`). The worktree still has no
  authorized CI or device result. Update this record after each future
  implementation/review cycle and never infer runtime success from static
  guards.
