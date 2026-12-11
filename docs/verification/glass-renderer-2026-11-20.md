# Glass renderer and native channel UI verification

Date: 2026-11-20. This record distinguishes compiler/API probes, renderer pixels, fake-backend interaction tests, and real provider authentication. No real account was used by the visual implementation agent.

## Compatibility evidence

- The official Google Maven BOM `2025.09.00` resolves Compose UI/Foundation `1.9.1` and Material3 `1.3.2`.
- Pinned `dev.chrisbanes.haze:haze:1.6.10`; its published Kotlin stdlib is `2.1.0`. AAR metadata does not force a newer AGP. Its `org.jetbrains.compose.*:1.8.0` wrappers resolve to AndroidX Compose `1.9.1` under the existing BOM.
- Independent Android project at `G:/project/minis ultra/.review/haze-compat/probe` used Kotlin/Compose compiler `2.1.0`, AGP `8.7.3`, compileSdk `36`, minSdk `26`. Haze and GraphicsLayer API compile plus AAR checks succeeded; production glass files were copied unchanged into that probe and compiled/packaged successfully.
- The official-login Activity, private contract transport, DTOs, capture readiness helper and existing WebKit `1.12.1` were also copied into the independent probe. `compileDebugKotlin` succeeded in 3 seconds. Toolbar/resource factories were stubs for this API probe; this does not prove the complete app builds or that official provider login succeeds.

Logs and downloaded POM/AAR/source evidence are under `G:/project/minis ultra/.review/haze-compat/`.

## Renderer pixels on API 35

The probe used alternating blue/yellow stripes behind a GlassSurface, with sharp foreground text. Device: running x86_64 Android emulator, API 35. Captured files:

| File | Observed result | Limit |
| --- | --- | --- |
| `.review/haze-compat/backdrop-api35.png` | Underlying stripe edges softened; foreground text stayed sharp | Renderer fixture, not a product route |
| `.review/haze-compat/fallback-api35.png` | Reduce-transparency preference disabled blur and applied stronger tint | Preference path on API35, not API26 device evidence |
| `.review/haze-compat/dialog-api35.png` | GlassScaffold top chrome and separate-window alert sampled the page source | Product dialog positions still need route checks |
| `.review/haze-compat/sheet-api35.png` | Revealed incorrect effect bounds when attached to Material3 ModalBottomSheet outer modifier | Retained as failure evidence |
| `.review/haze-compat/sheet-fixed-api35.png` | Effect moved inside the sheet content and now followed its bottom-positioned surface | Drag-handle centering received a subsequent local fix; product resize/IME checks remain pending |

The sheet failure was fixed by making M3's outer container transparent and placing one GlassSurface around the sheet's own drag handle/content. It was not hidden by removing blur. HomeNavigationScaffold also publishes its content source to overlay hosts placed after an inner Scaffold, so ChatSheetsHost does not accidentally lose the page source when it is outside that Scaffold's composition-local scope.

No frame-time, memory, real-device API26 fallback, or all-routes performance result has been measured by the visual implementation agent. No speed percentage is claimed.

## Behavioral tests

The isolated Kotlin/JUnit launcher at `.review/channels-vm/` first ran four ViewModel tests and found a real same-frame double-submission failure: expected one repository action, observed two. Synchronous operation tokens fixed the race; the same four tests then passed. Adding three login-schema tests produced a seven-test passing run before the later official-login features were added. Latest integrated source must be rerun by the root verification pass.

New product test sources:

- `A2aChannelsViewModelTest`: selected-channel account/model isolation; required-field rejection; cross-channel SMS challenge rejection; one operation for a double submission.
- `A2aLoginSchemaTest`: ordered non-secret defaults and conditional visibility; hidden/undeclared inputs excluded; secret defaults not synthesized; missing condition key differs from empty string.
- `IsolatedLoginProcessLeaseTest`: suffix initialization happens once across consecutive flows; an unrelated flow cannot acquire or release another flow's private suffix lease.
- `OfficialLoginContractTest`: exact HTTPS host checks; URL user-info and executable schemes rejected; explicit loopback capability; declared capture source checks; cookie readiness claims and storage rules survive private transport.
- `NativeChannelsUiTest`: fake repository verifies channel isolation, schema-driven credential fields, SMS send/submit states, visible action errors and help dismissal outside the popup.
- `NativeChannelsVisualCaptureTest`: real composables with fixture account data, light/dark directory, account detail, login and fontScale2.0 screenshots.
- `OfficialLoginProfileTest`: fixture-only cookies do not cross WebKit profiles; channel-owned cookie/storage data can be cleared after WebView destruction; isolated fallback Activity can open twice against a local fixture page.

Android instrumentation tests and product screenshots remain pending execution in this record. Fake-backend tests cannot prove real SMS delivery, third-party CAPTCHA, QR completion, token exchange, account renewal, balance retrieval, or any provider accepting the resulting session.

## Native login boundaries

- Native SMS is the first supported entry; official browser flows follow module declarations; hand-entered credentials are shown only when `credentialFallbackAllowed` is declared.
- Official web content is an authentication flow host, never an independent management panel. Management Panel/Auth/Tweaks and bundled UI ZIP are removed by the root integration; legacy intents redirect to native channel management.
- Each channel has a separate WebKit profile assigned before settings/navigation. The app clears that profile's browsing data before and after a login flow and never reads Chrome's stored cookies. Only module-declared domains/cookie names and exact origin/storage keys are captured, within this user-initiated flow. WebKit keeps a loaded profile in process memory; stale profile entries are eligible for deletion only after process restart and are cleaned during a later login flow.
- Devices without MULTI_PROFILE use a dedicated suffix process on API28+; the suffix is initialized once and only one fallback flow may own it. Only that private suffix storage may be cleared. Unsupported older WebView configurations fail closed and show the WebView update prompt.
- Embedded login additionally requires WebKit's `DELETE_BROWSING_DATA` engine feature. Legacy CookieManager/WebStorage deletion lacks a completion boundary for all site data and is insufficient for reusing a login profile; those engines show the update prompt. The profile/isolated-process lease remains held until asynchronous cleanup completes, including cancellation during initial cleanup.
- Captured user-agent metadata comes from the actual login WebView. The module decides whether to consume it; the UI does not generate a global fingerprint or change ordinary API masking settings.
- JWT cookie claims are readiness hints only. Captured sessions still undergo module-side validation. Capture values, callback URLs and opaque flow state are not logged or shown in UI.

## Coverage

`glass-coverage-2026-11-20.csv` is generated by `scripts/ci/build_glass_coverage.py`. It records source/host/material/migration/rendered status. All UI rendered statuses remain `pending`; two nonvisual sources are explicitly `not-applicable`. Imports are not rendering evidence. The native channel page replaces the old A2A settings View UI. Legacy panel/login classes are compatibility redirects, not active web-management pages. Content-specific colors, terminal text, media and official web pages stay sharp; their native chrome shares the material system.

## Follow-up review of the 14 unclassified sources

This is a source migration review, not a visual acceptance result. The regenerated inventory has 171 entries: 103 migrated, 61 via shared shell, three replaced compatibility entries, two nonvisual/not-applicable and two partial. There are no unclassified `migration=pending` entries; 169 rendered checks remain pending and two are not applicable.

| Source (relative to `src/android/app/src/main/java/com/openminis/app/`) | Disposition and source evidence | Rendered acceptance still required |
| --- | --- | --- |
| `auth/OAuthRedirectActivity.kt` | Not applicable: manifest `Theme.NoDisplay`; `onCreate` forwards, opens MainActivity and finishes without installing a view | No UI is claimed |
| `share/ShareReceiverActivity.kt` | Actual UI, not a pure relay: `promptProviderImportOrAttach` now installs `MinisTheme` and `MinisAlertDialog`. Import, attach, Back and outside-dismiss paths retain their existing business actions | Import JSON; attach/cancel; Activity recreation; light/dark bars |
| `ui/chat/AnchorPopup.kt` | Not applicable for material ownership: geometry/properties/content delegate only. Its actual slash/mention surfaces in `ChatComposerSection` and move capsule in `ChatScreen` now use shared glass | Caller popups still require independent visual/focus/IME checks |
| `ui/chat/ChatSheetsHost.kt` | Via shared shells: visibility dispatch to `MinisAlertDialog` and the existing Browser, MoveToSession, TokenUsage, memory, skills, MCP, thinking and model sheet implementations | Every shown sheet; window alignment, IME and dismissal |
| `ui/chat/ChatTopRightSecondRow.kt` | Both plan/subagent popup Column backgrounds use one strong shared material each | Both menus, outside click, narrow width |
| `ui/chat/GenUiCard.kt` | Partial: fullscreen native header uses glass. Inline code canvas and sandbox WebView are content; no captured-WebView-pixel result is claimed | Fullscreen/source switching and actual AndroidView rendering |
| `ui/chat/MinisMarkdownTextToolbar.kt` | Toolbar popup uses one strong `GlassSurface`; opaque inner scrolling-row background removed | Selection anchoring, scrolling, outside dismissal, both themes |
| `ui/chat/MinisTextKitGesture.kt` | Toolbar, inline child submenu and overflow menu use strong `GlassSurface`; semantic selection handle dots remain sharp | All three popup layers, selection/drag and viewport clamping |
| `ui/chat/PastedTextBuffer.kt` | Read-only preview Dialog uses strong `GlassSurface`; existing text-height cap and scrolling retained. Buffer code and thumbnail chips are not page surfaces | Large paste scrolling, close and both themes |
| `ui/components/FullscreenImageViewer.kt` | Image-only retained source supplies separate close/action glass controls; black canvas and image remain sharp | Pinch/pan, source coordinates, chrome hide/show, immersive restoration |
| `ui/components/ImageGalleryViewer.kt` | Pager-only retained source supplies separate close, caption and action glass controls | Paging while zoomed, caption truncation, source coordinates and dismissal |
| `ui/media/InlineMediaPlayer.kt` | Partial: fullscreen native chrome uses shared dark material against an explicit Compose matte. `VideoView` owns a separate SurfaceView; its video pixels are not captured by this source. Inline audio/video cards remain semantic content without a live effect per row | Platform video z-order, play/seek/drag-dismiss and controls. Real video backdrop capture is not implemented or claimed |
| `ui/settings/ModelSlotPicker.kt` | One full-window strong glass surface; lazy-list item containers transparent, without per-row blur | Search/large catalog, selection, both themes and large font |
| `ui/settings/ProviderDetailPoolSection.kt` | Via `SettingsSection` glass in `SettingsComponents` plus `MinisAlertDialog` for removal; no separate Scaffold | Pool add/remove/mode interaction and grouped section rendering |

Production files changed in this follow-up are the 10 material-owning files above (ShareReceiver, ChatTopRightSecondRow, GenUiCard, both text-toolbar files, PastedTextBuffer, both image viewers, InlineMediaPlayer and ModelSlotPicker), plus `ChatComposerSection`, `ChatScreen`, `ui/glass/GlassSurface.kt`, `ui/components/StandaloneSystemBars.kt`, `a2a/A2aSettingsActivity.kt` and `ui/channels/ChannelOfficialLoginActivity.kt`. The other four reviewed sources retain their existing behavior and now have explicit inventory evidence.

`GlassSurface` gained an optional tint color so immersive media can retain light controls on dark material in either application theme. Image and pager captures exclude their control surfaces; menu and picker rows do not each create a source/effect. The Gen UI inline code canvas, media pixels and selection handles retain their content-specific colors.

The channel screenshot review exposed light-theme status-bar contrast and a stale dark-theme navigation bar. `StandaloneSystemBars` now applies edge-to-edge plus explicit icon contrast derived from the actual MaterialTheme. Only the standalone A2A management/login Activities and the share prompt opt in; MainActivity's existing system-bar policy is unchanged. `NativeChannelsVisualCaptureTest` uses that same helper so its next run can validate the production policy. The official-login change is visual only: existing per-channel profiles, cleanup completion gate, asynchronous lease ownership and capture rules were preserved.

Checks run for this follow-up: `python scripts/ci/build_glass_coverage.py`; `python scripts/ci/check_architecture_policy.py --update-baseline` (OK, 1658 files; ceilings only tightened); `git diff --check` (no whitespace errors). ShareReceiverActivity alone was added as a named presentation entry, without exempting its share package. No Gradle command or device acceptance run was performed by this agent during this follow-up; the root owns the final integrated build/test run. The material, media-source and system-bar changes above therefore still require integrated compilation and route screenshots.
