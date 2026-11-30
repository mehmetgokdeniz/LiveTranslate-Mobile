# UI/UX Design System & Screen Specification — LiveTranslate Mobile

LiveTranslate Mobile adopts an **OLED Dark-First Cinematic Design System**: ultra-clean dark obsidian surfaces that keep visual distraction near zero when jumping between videos and settings, paired with electric indigo and live-cyan accents and a glassmorphic, readability-engineered floating subtitle overlay.

---

## 1. Deterministic Design Tokens

### 1.1 Color Palette (OLED Dark-First Primary + Optional Light Theme)

| Token Name | Dark Theme (Default) | Light Theme (Optional) | Semantic Usage |
| :--- | :---: | :---: | :--- |
| `brandPrimary` | `#6366F1` | `#4F46E5` | Primary CTA buttons, active tab indicator, Pro highlights |
| `brandPrimaryContainer` | `#1E2146` | `#E0E7FF` | Selected chips, active glossary card tint |
| `brandAccent` | `#22D3EE` | `#0891B2` | Live streaming pulse indicator, Self-Hosted active badge, waveform |
| `bgCanvas` | `#0B0E14` | `#F8FAFC` | Root screen scaffold background (OLED-friendly near-black) |
| `bgSurface` | `#131823` | `#FFFFFF` | Cards, bottom sheets, bottom navigation bar |
| `bgSurfaceElevated` | `#1C2333` | `#F1F5F9` | Input fields, language pickers, secondary cards |
| `borderSubtle` | `#252E42` | `#E2E8F0` | 1 dp hairline dividers and card borders |
| `textPrimary` | `#F8FAFC` | `#0F172A` | Headings, primary copy, finalized transcripts |
| `textSecondary` | `#94A3B8` | `#475569` | Captions, metadata timestamps, secondary labels |
| `textMuted` | `#64748B` | `#94A3B8` | Disabled controls, placeholder text |
| `semanticSuccess` | `#10B981` | `#059669` | Connected/Healthy server badge, Pro active, Synced icon |
| `semanticWarning` | `#F59E0B` | `#D97706` | DRM blocked banner, Reconnecting badge, Low quota (<10%) |
| `semanticDanger` | `#EF4444` | `#DC2626` | Stop session button, Quota exhausted, Delete account, Errors |

### 1.2 Floating Subtitle Overlay Specific Tokens (Always High-Contrast Dark)
*Regardless of system Light/Dark theme, the floating overlay uses cinema-grade contrast tokens over video content:*
- `overlaySurfaceBase`: `#080A0F` with user-configurable alpha (`0%` to `90%`, default `68%` -> `#AD080A0F`)
- `overlayBorderGlass`: `#26FFFFFF` (`1 dp` subtle translucent stroke when opacity > `15%`)
- `subtitleFinalText`: `#FFFFFF` (`100%` opacity, `1.5 dp` dark drop shadow `#CC000000` for readability even at `0%` background opacity)
- `subtitleDraftText`: `#B8D6E4FF` (`72%` opacity soft ice-white, italic)
- `subtitleSourceText`: `#CCCBD5E1` (`80%` opacity muted slate, `0.78x` main font size)
- `controlPillBg`: `#CC131823` (`80%` dark frosted pill with `#33FFFFFF` hairline border)

### 1.3 Typography Scale
- **Primary UI Font:** `Plus Jakarta Sans` (bundled TTF in `res/font/`, fallback `Roboto`)
- **Subtitle Overlay Font:** `Inter` (optimized legibility & diacritics for Turkish `çğıöşü`, European, Cyrillic; system fallback for CJK/Arabic)
- **Monospace / Telemetry Font:** `JetBrains Mono` (latency `ms`, server URLs, `.srt` timestamps, remaining quota `mm:ss`)

| Token | Font Family | Size | Weight | Line Height | Usage |
| :--- | :--- | :---: | :---: | :---: | :--- |
| `displayTitle` | Plus Jakarta Sans | `26 sp` | Bold (`700`) | `32 sp` | Onboarding titles, Quota hero number |
| `screenTitle` | Plus Jakarta Sans | `20 sp` | SemiBold (`600`) | `26 sp` | TopAppBar titles |
| `sectionHeader` | Plus Jakarta Sans | `15 sp` | SemiBold (`600`) | `20 sp` | Card headers, settings group titles |
| `bodyPrimary` | Inter | `15 sp` | Regular (`400`) | `22 sp` | Transcript history, descriptions |
| `bodySecondary` | Inter | `13 sp` | Regular (`400`) | `18 sp` | Metadata, helper subtitles |
| `labelChip` | Plus Jakarta Sans | `12 sp` | SemiBold (`600`) | `16 sp` | Badges, status chips, nav labels |
| `monoMetric` | JetBrains Mono | `13 sp` | Medium (`500`) | `18 sp` | `420 ms`, `29:45 left`, `wss://...` |
| `overlaySubtitle` | Inter | `18 sp` (default, `14–28 sp`) | Medium (`500`) | `1.32em` | Floating translated subtitle text |

### 1.4 Geometry, Spacing & Touch Targets
- **Spacing Grid:** Strict `4 dp` base unit (`xs = 4 dp`, `sm = 8 dp`, `md = 12 dp`, `lg = 16 dp`, `xl = 24 dp`, `xxl = 32 dp`).
- **Corner Radii:**
  - `radiusSm = 8 dp` (chips, small badges)
  - `radiusMd = 14 dp` (inputs, list items, floating subtitle box)
  - `radiusLg = 20 dp` (primary cards, bottom sheets)
  - `radiusPill = 999 dp` (primary Start CTA, mode switcher, edge control pill)
- **Touch Targets:** Minimum `48 dp x 48 dp` for all interactive elements inside the main app; `36 dp x 56 dp` minimum touch handle for the Edge Control Pill (with `48 dp` hit slop).

---

## 2. Reusable Core Compose Components Specification

All components MUST live in `android-app/app/src/main/java/com/livetranslate/mobile/ui/components/` and stay `<= 200` lines each:

1. **`PrimarySessionButton`**: Full-width `56 dp` pill CTA.
   - `IDLE`: Electric Indigo `#6366F1` gradient fill, play/subtitle icon, `"Start Live Translation"`.
   - `CONNECTING`: Indigo with subtle `CircularProgressIndicator` (`20 dp`), `"Connecting..."`.
   - `STREAMING` / `PAUSED_BY_USER` / `IDLE_SLEEP`: Danger `#EF4444` tonal fill with pulsing `#22D3EE` dot, `"Stop Live Translation"`.
2. **`ConnectionModeSegmentedToggle`**: Two-segment pill (`Cloud` | `Self-Hosted`). Locked with tooltip banner if a session is currently active.
3. **`LanguagePairCard`**: Horizontal elevated card (`bgSurfaceElevated`) displaying `[Source: Auto-Detect ▾]  ⇄  [Target: Turkish ▾]`. Tapping either opens a searchable `LanguagePickerBottomSheet` with recently used languages pinned at top.
4. **`QuotaStatusCard`**: Shown in `CLOUD` mode. Displays tier pill (`FREE` or `PRO`), linear progress bar (`remaining_seconds / cycle_allowance_seconds`), monospace `MM:SS remaining`, reset date, and `"Upgrade"` CTA (when `FREE` or `< 15%` remaining).
5. **`ServerHealthBadge`**: Shown in `SELF_HOSTED` mode. Displays truncated host (`my-rtx.ts.net`), green/amber/red status dot, measured RTT (`38 ms`), and capability tags (`NLLW` / `Hybrid LLM`).
6. **`StatusBanner`**: Compact inline banner (`Warning`, `Danger`, `Info`) with icon, single-sentence message from `ERROR_CATALOG.md`, and optional action button (`Retry`, `Upgrade`, `Configure`).
7. **`EmptyStateView` / `SkeletonList` / `ErrorRetryView`**: Standardized non-happy states for History, Vocabulary, Glossaries, and Quota Ledger screens.

---

## 3. Floating Overlay & Edge Control Pill Layout Specification

### 3.1 `PORTRAIT_VERTICAL_VIDEO` Geometry (Reels, TikTok, Shorts)
```text
+--------------------------------------+
|  [Underlying Vertical Video Player]  |
|                                      |
|                                   [♥]|  <- Right-hand social icons
|                                   [💬]|     (64 dp right clearance!)
|  +---------------------------+    [↗]|
|  | [Optional dim source src] |       |  <- Default Y = 70% height
|  | Mimariye yakından bakarsa-|  [||] |  <- Edge Control Pill (right/left edge)
|  | nız darboğazı görürsünüz. |       |     (snaps to nearest edge)
|  +---------------------------+       |
|  @creator  Video caption text...     |  <- Bottom 25% kept completely clear
+--------------------------------------+
```
- **Subtitle Box Width:** `screenWidth - 16 dp (left) - 64 dp (right)` (approx `78%` width, left-aligned so it clears TikTok/Reels right-side buttons).
- **Default Vertical Position:** `70%` of usable screen height (`y_ratio = 0.70f`, draggable between `0.15f` and `0.85f` when unlocked; persisted to DataStore).
- **Max Visible Lines:** Configurable `2–4` lines (`default = 3`); smoothly scrolls upward as new utterances arrive.

### 3.2 `LANDSCAPE_CINEMA` Geometry (YouTube, Twitch, Udemy, VLC)
```text
+------------------------------------------------------------------+
|                   [Full-Screen Landscape Video]                  |
|                                                                  |
|                                                             [||] | <- Edge Pill
|      +----------------------------------------------------+      |
|      |  Mimariye yakından bakarsanız bir darboğaz fark    |      | <- 85% width,
|      |  edeceksiniz. (Final white)                        |      |    24 dp above
|      +----------------------------------------------------+      |    bottom inset
+------------------------------------------------------------------+
```
- Automatically activates on `Configuration.ORIENTATION_LANDSCAPE`.
- Width `85%`, horizontally centered, `24 dp` above bottom safe inset (`y_ratio = 0.84f` default).

### 3.3 Draft -> Final Visual Hierarchy & Transitions
- **Draft (`status == "draft"`):** Rendered in `subtitleDraftText` (`#B8D6E4FF`, italic). Updates incrementally via `utt_id` without flickering or shifting previously finalized lines.
- **Final (`status == "final"`):** Crossfades color (`180 ms` `animateColorAsState`) from `subtitleDraftText` to crisp `subtitleFinalText` (`#FFFFFF`, `FontWeight.Medium`). If `polished_by_llm == true`, a subtle `6 dp` indigo sparkle dot flashes once beside the line for `800 ms` (optional visual cue, zero clutter).
- **Overlay State Banners:**
  - `DRM_BLOCKED`: Compact amber strip inside overlay box: `"DRM Protected — Internal audio capture blocked by this app."`
  - `RECONNECTING`: Subtle pulsing cyan pill: `"Reconnecting (buffering 3s)..."`
  - `IDLE_SLEEP`: Subtitle box collapses cleanly to `0 dp` height (invisible over paused video); Edge Pill dims to `35%` opacity with a tiny moon icon.

### 3.4 Click-Through Lock & Edge Control Pill (`OverlayControlPill`)
- **When Unlocked:** Main subtitle box accepts vertical drag gestures (showing a subtle `24 dp` drag bar at top during drag).
- **When Locked (`click_through_locked == true`):** Main subtitle box applies `WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE`; touches pass straight to YouTube/TikTok underneath.
- **Edge Control Pill (`36 dp x 56 dp`):** Always remains touchable in its own lightweight `WindowManager` layout, snapping magnetically to the left or right screen edge (user-draggable along the edge).
  - **Single Tap:** Toggle **Pause / Resume** (`PAUSED_BY_USER` <-> `STREAMING`).
  - **Long Press (or Expand Tap):** Expands a compact horizontal glassmorphic mini-bar (`48 dp` height) with 5 icon actions:
    1. **Lock / Unlock Click-Through** (Padlock icon)
    2. **Dual Language Toggle** (Show/Hide `source_text`)
    3. **Quick-Save Last Utterance** (Bookmark icon -> saves directly to Room `vocabulary_entries` with toast confirmation)
    4. **Quick Language Swap / Picker**
    5. **Stop Session** (Red Stop icon)

---

## 4. Screen-by-Screen Layout & Interactive State Mapping

### 4.1 `onboarding/permissions` (Permission Wizard)
- **Layout:** Clean 3-card vertical checklist with progress bar (`1/3`, `2/3`, `3/3`):
  1. **Notifications (`POST_NOTIFICATIONS`)** — Required for background service controls.
  2. **Display Over Other Apps (`SYSTEM_ALERT_WINDOW`)** — Required for floating subtitles (deep-links to Android Settings overlay toggle and auto-advances on `ON_RESUME`).
  3. **Internal Audio Capture (`MediaProjection`)** — Clear privacy card stating *"We never record your screen or save audio. Android uses this system consent solely to read digital playback audio without headphones."*
- **Footer CTA:** `"Continue to App"`.

### 4.2 `auth/login` & `auth/register`
- **Layout:** Centered brand emblem + headline `"Live Subtitles for Every Video"`.
  - Primary Button: `"Continue with Google"` (Android Credential Manager).
  - Divider `"or sign in with email"`.
  - Outlined `Email` and `Password` fields with inline validation errors.
  - Secondary CTA: `"Sign In"`.
  - Bottom quiet link: `"Have your own GPU PC? Use Self-Hosted Mode without an account ->"` (switches `connection_mode = SELF_HOSTED` and enters `home` directly!).

### 4.3 `home` (Tab 1 — Main Cockpit)
- **Top Bar:** App title + Connection Mode pill (`Cloud` | `Self-Hosted`) + Active Session status dot.
- **Status Card:** `QuotaStatusCard` (Cloud) OR `ServerHealthBadge` (Self-Hosted).
- **Language Pair Card:** `[Auto-Detect] ⇄ [Turkish]`.
- **Translation Options Card:**
  - Quality Toggle: `Instant Draft (NLLW)` vs `Hybrid Polish (NLLW + LLM)` (shows `PRO` crown badge if `USER_FREE`; tapping opens `paywall`).
  - Active Glossary Picker: `"None"` or selected `CustomGlossary` chip (e.g., `"Tech & Dev (18 terms)"`).
- **Quick Tips Strip:** 1-line dismissible tip for adding the **Android Quick Settings Tile** for 1-tap launch inside YouTube/Reels.
- **Pinned Bottom CTA:** `PrimarySessionButton` (`Start Live Translation`).

### 4.4 `history` (Tab 2) & `history/detail/{sessionId}`
- **List Screen (`history`):** Search input (FTS4 queries across both `source_text` and `translated_text`), session cards showing title, language pair pill (`EN -> TR`), date/time, utterance count, Cloud Sync status icon (if `PRO` sync ON), and swipe-to-delete with Undo Snackbar.
- **Detail Screen (`history/detail/{sessionId}`):** Editable session title, Export menu (`.srt` SubRip / `.txt` Plain Text via Android Share Sheet), scrollable chat-like utterance list showing timestamp, `source_text`, `translated_text`, LLM polish badge, and tap-to-save-word action opening `SaveVocabSheet`.

### 4.5 `library` (Tab 3 — Vocabulary & Glossaries)
- **Top Segmented Tabs:** `[Vocabulary (N)]` | `[Glossaries (M/20)]`.
- **Vocabulary View:** Searchable flashcard-style rows (`term` -> `translation`, language pill, expandable original video context sentence, delete action).
- **Glossaries View:** Cards displaying glossary name, language pair, term count (`14 / 50`), `"Set Active"` radio toggle, and FAB `"+ New Glossary"`.
- **Glossary Editor (`library/glossary/{glossaryId}`):** Name input, source/target language dropdowns, dynamic list of `Source Term` -> `Target Term` pairs with inline add/remove and `50`-term counter badge.

### 4.6 `settings` (Tab 4) & Sub-Screens
- **Grouped Preference Cards:**
  1. **Connection & Server:** Mode selector (`Cloud` / `Self-Hosted`), Custom Server URL & Health Test (`settings/self-hosted`).
  2. **Overlay Appearance:** Live Preview & Style Customizer (`settings/overlay-style`), Default Click-Through Lock behavior.
  3. **Account & Subscription (Cloud):** Profile info, Subscription tier + `"Manage / Upgrade to Pro"` (`paywall`), Quota Ledger (`settings/quota-ledger`), Opt-in **Cloud Sync** switch (locked with `PRO` badge for `FREE`), `"Sign Out"`, and `"Delete Account"` (double-confirm `"DELETE"` per Google Play policy).
  4. **App & Privacy:** Theme (`OLED Dark` / `Light` / `System`), Zero-Audio-Storage Privacy Guarantee sheet, Open-Source Licenses & App Version.

---

## 5. Accessibility & Platform Adaptation Rules

1. **WCAG Contrast Compliance:** All main app text MUST meet `>= 4.5:1` contrast ratio (`>= 3:1` for large text); floating overlay text MUST maintain readability over bright white video scenes via mandatory `#CC000000` drop shadow + configurable dark backing.
2. **TalkBack & Semantics:** Every icon-only button (including `OverlayControlPill` actions) MUST declare explicit `Modifier.semantics { contentDescription = ... }` and `Role.Button`.
3. **Edge-to-Edge Safe Insets:** Main Compose screens MUST use `enableEdgeToEdge()` and apply `WindowInsets.systemBars` / `imePadding()`; `FloatingSubtitleService` MUST query `WindowMetrics.windowInsets` so subtitles never overlap camera cutouts/notches or navigation gesture pills.
4. **System Font Scale Safety:** Inside the main app, honor Android system font scaling up to `200%` without clipping; inside the floating overlay, clamp effective subtitle scale to `[14 sp, 32 sp]` so subtitles never consume the full video viewport.
5. **Android 14/15 Predictive Back:** Support standard `BackHandler` and Jetpack Navigation Compose predictive back animations across all sub-screens.
