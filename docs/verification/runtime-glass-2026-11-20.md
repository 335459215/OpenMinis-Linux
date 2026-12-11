# Runtime, native channels and glass integration verification

Date: 2026-11-20. Branch: `dev`; `main` retains its upstream-sync role. This record covers integration work, not proof of every provider's live account behavior.

## Verified boundaries

The native channel directory hosts independent modules, per-channel accounts, model mappings and module-owned actions. Public model selection enters the routing facade; a selected module request carries its exact channel/account target to the private local bridge. Removing or disabling a registered source fails closed. Headers owned by another account do not transfer to the selected account. The bundled Agent2API management website is retired.

The Android login host uses only module-declared official hosts, cookie names and storage fields. Channels have separate WebKit profiles. AndroidX WebKit cannot delete a profile already loaded in the current process; the host therefore clears that profile's browsing data before navigation and after completion/cancellation, and deletes eligible stale entries after a process restart. The profile lease stays held until asynchronous deletion completes. Cancellation during initial deletion reuses that operation and never navigates. A synchronous deletion failure keeps the lease and reports failure.

Complete embedded-login cleanup requires `DELETE_BROWSING_DATA`; older engines show the WebView update prompt. Cookie deletion plus legacy `WebStorage.deleteAllData()` has no equivalent completion guarantee and is not treated as a complete reset. Devices without `MULTI_PROFILE` use a private suffix process on API28+ only when complete browsing-data deletion is supported. Official external-browser login does not read Chrome's cookie store.

Official API references: [ProfileStore](https://developer.android.com/reference/androidx/webkit/ProfileStore), [Profile](https://developer.android.com/reference/androidx/webkit/Profile), [WebStorageCompat](https://developer.android.com/reference/androidx/webkit/WebStorageCompat).

## Completed checks

| Check | Observed result | Limit |
| --- | --- | --- |
| Schema drift replay | Passed; 23 exported versions | Migration replay is not live-device recovery evidence |
| CJK literal ratchet | Passed; 102 baselined files, 864 literals | Existing literals remain in the baseline |
| Architecture policy | Passed after the login additions; no debt cap increase | Static boundaries are not a full semantic code review |
| Native runtime pin checks | Both shipped artifacts match lock hashes, lengths, Android ARM64 ELF and interpreter | Does not execute ARM64 binaries on the x86 emulator |
| Release private-asset baseline | Passed | Does not exercise native provider login |
| NDK r29 CMake build | Crash handler, signal bridge and Jieba JNI compiled/linked | Uses an isolated build directory, not device execution |
| Login cleanup state machine, isolated JUnit | 3/3 passed | Tests lifecycle ordering with controlled deletion callbacks |
| Model dispatch regression, isolated JUnit | 6/6 passed | Uses deterministic transports and a router fixture |
| Full integrated JVM suite | 6,806 tests; zero failures/errors; six skipped | Executed with isolated UI-host build configuration; skips are not passes |
| Clean-source native runtime build | Server and Web provider ARM64 builds passed; server hash stable across three same-path builds | Cross-directory byte identity is not established |
| Native runtime source guards | 14/14 offline regressions passed | Ignored caches remain allowed; not a hermetic build claim |
| Clean-source server behavior tests | 6/6 Rust tests passed | No live external provider account used |

The production CMake lookup now accepts NDK r29's Android aarch64 `libunwind.a` in Clang's target resource directory. It never selects the host `libunwind.so`.

Earlier integrated JVM execution ran 6,803 tests and found four failures. One was an obsolete MCP error-message assertion. Three warm-coordinator fakes bound a production routing identity but had no installed application routing runtime. Their test resolver now explicitly bypasses the production registry; a resolver returning null no longer falls through to that registry. The fresh full run after the last production UI edits ran 6,806 tests with zero failures/errors and six skipped. The complete XML results were retained under `G:/project/minis ultra/.review/unit-all-6806/`; log `runtime-final-all.log` also records the separate AndroidTest compile failure on an invalid WebView test assertion, subsequently removed.

The full-suite timing report identified `BackupZipTest` at 246.193 seconds and `AgentToolDispatchCoverageTest` at 9.392 seconds. A thread sample during symbol scanning led to indexing object/class declarations once instead of repeatedly scanning all source files for each symbol. The guard's final focused result and timing still need recording; no application latency improvement is inferred from this test-only change.

The shipped server payload now comes from the tested clean source plus exact locked patch, with SHA256 `45cca3a8e8a57f862fce30f9805c9c12e88a4dc844d4c7c602e6df2b2d669733` and 20,016,152 bytes. The Web provider remains `fb91b9c09b3a91ac6a978322c56586e16bc6d2d82fd2a84395ea9c88832b9757`. Artifact pin checks passed after adoption. The build script rejects extra tracked/staged/nonignored untracked sources, supports linked worktrees and CRLF, preserves the caller's Git index, and checks the locked NDK version. The new 14-case offline guard is part of PR CI.

## Device and rendering evidence

The API35 x86 emulator has fixture screenshots for native channel directory/account/login pages in both themes and fontScale 2.0, alongside settings/runtime/toolbox captures. They are under `G:/project/minis ultra/.review/ui-captures-current/`. These are real composable pixels with fake data. No real provider login was initiated.

See `glass-renderer-2026-11-20.md` for the independent Haze renderer evidence and limits, and `glass-coverage-2026-11-20.csv` for source-by-source migration status. Source migration and rendered verification are recorded separately. API26 rendering and every product route have not been visually accepted.

## Remaining acceptance work

- Record the final full JVM, APK and instrumentation results after source freeze.
- Verify complete login cleanup on an engine supporting `DELETE_BROWSING_DATA`; the emulator's preinstalled WebView is version 124.
- Verify live SMS delivery, official challenges, token exchange, account renewal, keepalive, task/check-in completion and balance refresh with authorized test accounts. The channel login matrix records source-backed adapters and unsupported flows; it does not claim live success.
- ModelScope domestic/international do not yet have a verified OTP-to-inference-token exchange. Their documented API token flows remain available; unsupported login methods are not invented.
- Measure tool cancellation latency, route latency, scrolling frames, memory retention and restart recovery on appropriate devices. Passing deadlines and concurrency tests do not establish a percentage performance improvement.
- Exercise native channel execution on an Android ARM64 device and production packaging/signing separately from the isolated UI test APK.
