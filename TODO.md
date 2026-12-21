# Validation after 2.1.0

Keep the release experimental while any gate remains open. Record results
against the exact commit, flavor, device, ABI and attempt. Retain private
reports separately and exclude wallet data, secrets and network identifiers.

## Critical for funds and anonymity

- [ ] Race output and history refresh with account changes, close and background
  sync. Audit pending handle disposal against concurrent review, export and close.
- [ ] Run clean native builds with the updated patches for both ARM targets.
  Exercise nonzero-account message signing and clipboard access denial.
- [ ] Check corrupt preferences with a stale legacy proxy and RPC destination.
  No connection or LWS login may occur until a valid configuration is chosen.

- [ ] Validate opening, wrong credentials, failed setup and failed close on both
  ABIs. Confirm rejected sessions cannot sync or overwrite recovery files.
- [ ] Restore both v4 copy types and legacy v1–v3 backups on a second disposable
  device. Interrupt migration, encryption and rollback. Check profile isolation,
  missing keys, low storage and process death before removing any recovery copy.
- [ ] Exercise payments and sweeps on a private test network. Compare recipients,
  fees, change, account and selected inputs before signing. Reject unsupported imported
  multi-transaction sets. Check that failed storage withholds signed export and
  accepted broadcasts cannot be accidentally retried.
- [ ] Verify offline ANON and view-only NERO exchange. Keep NERO signed-file relay
  blocked pending native validation of the same submitted object, including
  substituted outputs, fees and change. Do not promise end-to-end relay.
- [ ] Verify SOCKS DNS, HTTP/TLS behavior, VPN loss and exclusions, in-flight
  refresh and LWS consent on real devices. Review native full-node trust
  separately from saved node ranking. Check for cross-profile activity.
- [ ] Validate lock, stealth, background sync, decoy, duress and wipe during
  interrupted operations. Check KeyStore failures with and without StrongBox.

## Release evidence

- [ ] Complete the [device matrix](ROADMAP.md) and resolve regressions from 2.1.0.
- [ ] Review compiler diagnostics including bc-ur shifts, easylogging++ nullability,
  deprecated APIs and Boost build output for each ABI. Check actual native
  linkage, CheckJNI, callbacks during teardown and memory pressure.
- [ ] Obtain clean owner-authorized Tests and Release results on the candidate
  with both lint reports, JVM and instrumented evidence and no skipped gates.
- [ ] Verify both app updates in place, signer pins, APK inventories, 16 KiB
  devices, library loading and checksums. Review third-party redistribution
  obligations and protection of release environments before publication.
- [ ] Obtain separate owner decisions for any tag, workflow or publication.
- [ ] Confirm main-only deployment and protection of the exact candidate tag.
  Keep required reviewers. Review the draft ID, tag, notes, APK signatures
  and remote digests before authorized publication.
