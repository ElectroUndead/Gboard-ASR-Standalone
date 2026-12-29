# Changelog

## v2.1.0-beta.2 (2026-12-29)

- **Real SwiftKey-Style One-Hand Mode:** narrow docked panel (Full / Left / Right, default 80%) with a floating side rail (Expand, Flip hand, Size & Blocks) over a clean backdrop.
- **Dynamic Live Panel Resizing:** drag the top grabber bar for height (75-135%), drag the inner edge in One-Hand mode for width (or pull past 92% to expand), or use continuous Width / Height / Bottom Offset sliders in Blocks & Size.
- **Directional Insert Arrows & Editor Polish:** updated insert indicators to ↑ В поле / ↓ В окно, added vector icons to the action picker, added the optional One-Hand toggle action, and fixed PopupWindow re-entrancy during drag gestures.

## [2.1.0-beta.1] - 2026-12-29

### Added
- **Live Dictation Panel Editor (Beta):** tap the pencil icon in the dictation panel (or long-press the background when the top bar is hidden) to pause recording and customize the panel live over your app.
- **Custom Buttons and Two-Row Layout:** reorder, replace, remove, or add actions across both button rows (Select, Copy, Paste, Clear, Clear All, Language, Engine, Insert Target, Newline, Send, Punctuation, Word Backspace, Cancel, Done, Settings).
- **Blocks, Size, and Adaptive Landscape Mode:** toggle top bar, status, waveform, timer, and tools row; adjust panel height and pause button position/size; landscape automatically switches the editor to a 2-column split layout and preserves active sessions across rotation.
- **Presets, Surfaces, and Accents:** 4 presets (Standard, Minimal, Editor, One-Hand), 3 surface styles (Card, Liquid Glass with improved light-theme contrast, Capsule), and 6 accent colors, synced in JSON settings backup with a reset card in Gboard ASR Patches.

## [2.0.0] - 2026-12-29

### Added
- Full 9-patch modular Gboard ASR Standalone suite (no GboardSamsung fork):
  - **GigaAM-Dev & Cloud Voice** with selectable offline native engines (`all`, `gigaam`, `tinyasr`, `none`), GigaAM GGUF (`GigaAM-Dev` / `Multilingual v2`), lightweight `TinyASR`, and cloud ASR (`ElevenLabs Scribe v2`, `Deepgram Nova-3`, `Groq Whisper v3 Turbo`).
  - **Voice Spacebar Trigger** (push-to-talk on the right edge of the spacebar + hide header mic option).
  - **External YDIC Dictionary** with full-dictionary prefix/typo lookup, next-word suggestions, stock strip hiding, and native toolbar reveal on dismiss.
  - **Per-app keyboard language** automatic language switcher per installed app.
  - **iOS Emoji** (`AppleColorEmoji.ttf`) and **iOS Keyboard Sounds** (standalone SoundPool + automatic pack extraction for upstream `vortexnode/GboardSamsung`).
  - **Disable telemetry & federated learning** and **Remove promotional banners**.
  - **Standalone Package Rename** (optional, default off) for installing side-by-side without `GboardSamsung`.
- Automated `patches-list.json` generation and one-link Morphe Manager `main` / `dev` channel support.

### Fixed
- Expert Mode 1-pass compatibility with unmodified upstream `vortexnode/GboardSamsung` (`SoftKeyView` post-bind helper hook leaves `SoftKeyView.bind` untouched so `GboardSoftKeyFamilyComposer` passes in any patch order).
- UTC timestamp format in `patches-bundle.json` for accurate relative time display in Morphe Manager.

## [1.5.0] - 2026-12-26

### Added
- Synced cloud ASR (ElevenLabs, Deepgram, Groq), live streaming transcript buffer, ping test, and Morphe dark settings UI.
