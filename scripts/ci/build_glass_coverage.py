#!/usr/bin/env python3
"""Build a reviewable source inventory; never infer a rendered pass from imports."""
import csv
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SOURCE = ROOT / "src/android/app/src/main/java/com/openminis/app"
OUTPUT = ROOT / "docs/verification/glass-coverage-2026-11-20.csv"
PATTERNS = {
    "scaffold": r"\b(?:Glass)?Scaffold\(",
    "sheet": r"\b(?:Glass)?ModalBottomSheet\(|\bStandardChatSheet\(|\bPickerSheetShell\(",
    "dialog": r"\b(?:Glass)?AlertDialog\(|\bDialog\(|\bMinisAlertDialog\(",
    "menu": r"\bDropdownMenu\(|\bMinisMenu\(|\bPopup\(",
}

# Source review decisions are explicit: a position/relay helper is not a screen,
# and native media pixels are not proof of a captured Compose backdrop.
AUDITED = {
    "auth/OAuthRedirectActivity.kt": (
        "Theme.NoDisplay relay", "none", "not-applicable",
        "onCreate forwards the callback, brings MainActivity forward and finishes; AndroidManifest declares Theme.NoDisplay; no view/content is installed",
    ),
    "share/ShareReceiverActivity.kt": (
        "MinisTheme / MinisAlertDialog", "strong import confirmation", "migrated",
        "promptProviderImportOrAttach installs the shared Compose dialog; normal share extraction still forwards to MainActivity; import/attach/cancel behavior retained",
    ),
    "ui/chat/AnchorPopup.kt": (
        "caller-owned popup content", "none in positioning wrapper", "not-applicable",
        "Only Popup geometry/properties/content delegation; actual glass surfaces live in ChatComposerSection slash/mention menus and ChatScreen move capsule, each requiring rendered checks",
    ),
    "ui/chat/ChatSheetsHost.kt": (
        "MinisAlertDialog / shared sheet implementations", "strong overlays", "via shared shell",
        "Host dispatches visibility only; MinisAlertDialog owns dialog material; MoveToSession/TokenUsage/SessionMemory/Skills/Mcps/Thinking/ModelPicker and Browser sheets own their shared shells",
    ),
    "ui/chat/ChatTopRightSecondRow.kt": (
        "glassMaterial", "strong plan/subagent popups", "migrated",
        "Both popup Column backgrounds use one shared material each; status markers and toolbar pills remain sharp",
    ),
    "ui/chat/GenUiCard.kt": (
        "shared fullscreen native chrome / sandboxed WebView", "glass header; clear code/web content", "partial",
        "Fullscreen native header uses shared material; inline code/card canvas stays semantic content; WebView pixels are not claimed as captured backdrop",
    ),
    "ui/chat/MinisMarkdownTextToolbar.kt": (
        "GlassSurface", "strong selection popup", "migrated",
        "MinisMarkdownTextToolbarHost owns one glass surface; removed opaque inner-row background; scroll, selection geometry and outside dismissal retained",
    ),
    "ui/chat/MinisTextKitGesture.kt": (
        "GlassSurface", "strong toolbar/submenu/overflow", "migrated",
        "All three menu Surface backgrounds migrated; selection handle dots are semantic drag controls, not blurred surfaces; no per-row capture",
    ),
    "ui/chat/PastedTextBuffer.kt": (
        "GlassSurface", "strong read-only preview", "migrated",
        "PastedTextPreviewDialog uses shared material and retains capped scrolling; buffer logic and attachment thumbnails are not page surfaces",
    ),
    "ui/components/FullscreenImageViewer.kt": (
        "image-only retained backdrop / glassMaterial", "dark glass native controls; clear image", "migrated",
        "AsyncImage is the sole media source; close/action controls sample that source and never capture themselves; immersive system-bar behavior retained",
    ),
    "ui/components/ImageGalleryViewer.kt": (
        "pager-only retained backdrop / glassMaterial", "dark glass caption/controls; clear images", "migrated",
        "HorizontalPager owns the retained source; close/caption/action surfaces sample it; image gesture and paging behavior retained",
    ),
    "ui/media/InlineMediaPlayer.kt": (
        "native fullscreen controls / matte-only retained source", "dark glass controls; clear platform video", "partial",
        "VideoView owns a separate SurfaceView; shared material samples only an explicit Compose matte, not video pixels; inline audio/video cards remain clear semantic content",
    ),
    "ui/settings/ModelSlotPicker.kt": (
        "GlassSurface", "strong picker dialog", "migrated",
        "One full dialog material; ListItem containers are transparent, retaining lazy search and selection without per-row blur",
    ),
    "ui/settings/ProviderDetailPoolSection.kt": (
        "SettingsSection / MinisAlertDialog", "grouped section and strong confirmation", "via shared shell",
        "AccountPoolSection uses SettingsSection material in SettingsComponents; removal confirmation uses MinisAlertDialog GlassSurface; no standalone Scaffold",
    ),
}


def classify(path: Path, text: str) -> tuple[str, str, str, str]:
    relative = path.relative_to(SOURCE).as_posix()
    if relative in AUDITED:
        return AUDITED[relative]
    if relative == "a2a/A2aSettingsActivity.kt":
        return "A2aChannelsScreen / GlassHost", "native channel chrome and grouped glass", "replaced", "Native independent channels; real platform authentication requires separate verification"
    if relative.startswith("a2a/") and path.name in {"A2aPanelActivity.kt", "A2aLoginActivity.kt"}:
        return "native channel compatibility redirect", "none", "replaced", "No management WebView; forwards existing intents to native channels"
    if path.name == "ChannelOfficialLoginActivity.kt":
        return "restricted official login flow host", "glass chrome; clear official web content", "migrated", "Per-channel profile; channel-only browsing data cleared before/after each flow with DELETE_BROWSING_DATA completion gate; official host/module capture rules only; platform OTP verification pending"
    if "GlassScaffold as Scaffold" in text or "GlassScaffold(" in text:
        return "GlassScaffold", "page/chrome", "migrated", "Content-specific semantic colors retained"
    if "fun SettingsScaffold(" not in text and "SettingsScaffold(" in text:
        return "SettingsScaffold / GlassScaffold", "page/grouped section", "via shared shell", "Check opaque custom child surfaces"
    if "GlassModalBottomSheet as ModalBottomSheet" in text or "GlassModalBottomSheet(" in text:
        return "GlassModalBottomSheet", "strong", "migrated", "Cross-window source alignment pending rendered check"
    if "GlassAlertDialog as AlertDialog" in text or "GlassAlertDialog(" in text:
        return "GlassAlertDialog", "strong", "migrated", "Cross-window source alignment pending rendered check"
    if "StandardChatSheet(" in text or "PickerSheetShell(" in text:
        return "shared sheet", "strong", "via shared shell", "Check nested opaque surfaces"
    if "MinisMenu as DropdownMenu" in text or "MinisMenu(" in text:
        return "MinisMenu", "strong", "via shared shell", "Popup/outside-click/focus pending rendered check"
    if "GlassSurface(" in text or "glassMaterial(" in text:
        return "GlassHost / GlassSurface", "role-specific", "migrated", "Native content may remain intentionally opaque"
    if path.name in {"TerminalScreen.kt", "WebPreviewFullscreenScreen.kt"}:
        return "native content chrome", "glass controls; clear content", "partial", "Terminal/WebView/media pixels intentionally not blurred"
    if "MinisTheme(" in text:
        return "MinisTheme / GlassHost", "ambient", "via shared shell", "Custom surfaces require visual check"
    return "needs route/parent inspection", "unknown", "pending", "Do not treat inventory membership as migration or render pass"


def main() -> None:
    rows = []
    for path in sorted(SOURCE.rglob("*.kt")):
        text = path.read_text(encoding="utf-8", errors="replace")
        kinds = [kind for kind, pattern in PATTERNS.items() if re.search(pattern, text)]
        if path.name.endswith("Screen.kt"):
            kinds.append("screen")
        if re.search(r"class\s+\w+Activity\s*:", text):
            kinds.append("activity")
        if not kinds or "/ui/glass/" in path.as_posix():
            continue
        host, material, migration, notes = classify(path, text)
        rows.append({
            "source": path.relative_to(ROOT).as_posix(), "kind": ";".join(kinds),
            "host": host, "material": material, "migration": migration,
            "rendered_check": "not-applicable" if migration == "not-applicable" else "pending", "notes": notes,
        })
    OUTPUT.parent.mkdir(parents=True, exist_ok=True)
    with OUTPUT.open("w", encoding="utf-8", newline="") as handle:
        writer = csv.DictWriter(handle, fieldnames=list(rows[0]))
        writer.writeheader()
        writer.writerows(rows)
    print(f"Wrote {len(rows)} source entries; rendered UI checks remain pending (nonvisual sources marked not-applicable): {OUTPUT}")


if __name__ == "__main__":
    main()
