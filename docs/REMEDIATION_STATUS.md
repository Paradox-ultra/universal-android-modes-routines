# Review remediation status (v0.2.0-alpha)

DONE = implemented and tested · PARTIAL = some acceptance criteria open · BLOCKED = needs something outside the repository · DEFERRED = as the review recommends.

| Item | State | What is in place | What is open |
|---|---|---|---|
| P0-01 Persistent execution | DONE | Checkpoint after each step, resume after process death and reboot, no replay of non-idempotent actions, persisted cancel, INTERRUPTED state, schema v2 migration. Unit tests; process death checked on the emulator with `kill -9` | Reboot during a wait was not checked on a device |
| P0-02 HTTP hardening | DONE | Scheme/host/DNS checks, blocked ranges, redirect re-validation, no header or body forwarding to another host, size and total-time limits, secrets over https only, POST never retried | DNS rebinding window narrowed, not eliminated (see PRIVACY.md) |
| P0-03 Mode restoration | DONE | Startup reconciliation, rollback on storage failure, no ownership from failed writes, serialized transitions | |
| P0-04 Physical devices | BLOCKED | Test plan: DEVICE_TEST_PLAN.md | Needs real phones |
| P0-05 Sensitive data | DONE | Keystore-encrypted secrets, only references in the database, redacted history, stripped exports | Plain (non-secret) variables are not encrypted, by design |
| P0-06 Release signing | PARTIAL | Signing config, manual CI release workflow, minified `qa` build tested on the emulator; see RELEASING.md | The owner's signing key |
| P1-01 Service lifecycle | PARTIAL | Runs only when needed, start failures alerted and shown, reconciled on boot, update and permission change | Battery impact on real phones |
| P1-02 Outcome accuracy | DONE | Child failures propagate, skipped is not success, retries recorded, history failures contained | |
| P1-03 Concurrency and cycles | DONE | Indirect cycles detected, setting writes serialized, deterministic start order | |
| P1-04 Capability-aware editor | DONE | Live status in the action picker, restricted features with a settings-panel fallback | |
| P1-05 Compatibility process | PARTIAL | Checklist and result template | Results from real phones |
| P1-06 Imports and backups | PARTIAL | Size, depth, count and version limits; migration test | Restore across two app versions |
| P1-07 Permission audit | PARTIAL | Checks at write time, revocation test, listener rebind | Android 10-16 not run |
| P1-08 Instrumentation tests | PARTIAL | 8 tests: migration, Room, settings, revocation, secrets, alarms, HTTP policy | Boot receiver, service, tile, notification listener, storage picker; not run in CI |
| P2-01 Timeline, P2-02 dry run | DONE | | |
| P2-03 AI, P2-04 marketplace, P2-05 sync | DEFERRED | | |
| P2-06 Accessibility | PARTIAL | Reduced motion, content descriptions, 48 dp targets on main controls | TalkBack, large fonts, usability tests |
