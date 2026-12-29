# BetterNotes — Warm Editorial Paper Design System

Synthesized from `nextlevelbuilder/ui-ux-pro-max-skill` (Jetpack Compose stack + UX pro rules) and `leonxlnx/taste-skill` (`workspace`, `print`, and `taste-copywriting` rules).

---

## Visual Direction: Warm Editorial Paper

**Mood:** Calm, tactile, unhurried, human-first. Feels like opening a fine cream linen notebook with warm espresso ink — never a developer tool or sterile spreadsheet.

**Light Mode ("Sunlit Vellum" — warmer global paper tone):**
| Token | Hex | Contrast / Role |
|---|---|---|
| `paperBackground` | `#F6EFE2` | Warm sunlit cream paper canvas (main screen & onboarding) |
| `paperSurface` | `#FDFBF6` | Warm lifted cotton note card & sheet surface |
| `paperSurfaceVariant` | `#ECE2D0` | Warm parchment linen for search bar, code blocks, table headers, pills |
| `paperSurfaceSubtle` | `#E4D8C2` | Quiet resting chip / toolbar background |
| `inkPrimary` | `#1E1A16` | Warm charcoal-espresso ink (15.6:1 on paperBackground) |
| `inkSecondary` | `#575049` | Warm stone body-secondary ink (6.8:1 on paperBackground) |
| `inkMuted` | `#696057` | Timestamps & metadata (5.2:1 on paperBackground) |
| `hairlineBorder` | `#DCD0BA` | Tactile parchment paper edge (crisp 1dp border) |
| `accent` | `#B45309` | Deep burnt ochre primary CTA (5.02:1 with `#FFFFFF`) |
| `onAccent` | `#FFFFFF` | Text on primary accent button |
| `accentSoft` | `#FCECC9` | Soft warm amber highlight wash |

**Note Reading View Controls (scoped exclusively to `NoteEditorScreen`):**
- **Warmth:** Continuous blend from Crisp Ivory (`#FAF8F4`) → Warm Cream (`#F5ECDC`) → Antique Parchment (`#EBDBC0`) in Light mode (and subtle candlelight shift in Dark Folio).
- **Text Size:** Smooth `85%–140%` scale applied cleanly across headings, body, annotations, tables, code cards, and math equations.
- **Paper Texture:** Seamless procedural cotton-paper grain & fiber `ShaderBrush` overlay with an On/Off toggle and `15%–100%` strength slider.

**Dark Mode ("Candlelit Folio"):**
| Token | Hex | Contrast / Role |
|---|---|---|
| `paperBackground` | `#161412` | Deep warm obsidian charcoal (never pure `#000000` or cold blue-slate) |
| `paperSurface` | `#1F1C19` | Elevated warm folio card |
| `paperSurfaceVariant` | `#2A2520` | Warm umber search bar, code card, table header |
| `paperSurfaceSubtle` | `#24201C` | Quiet chip / toolbar surface |
| `inkPrimary` | `#F5EFE6` | Warm parchment ivory ink (15.1:1 on paperBackground) |
| `inkSecondary` | `#C7BEB2` | Warm ash secondary ink (9.7:1) |
| `inkMuted` | `#9C9286` | Timestamps & subtle captions (5.6:1) |
| `hairlineBorder` | `#352F29` | Distinct warm folio hairline border |
| `accent` | `#E5953F` | Luminous amber primary CTA (8.2:1 on paperBackground) |
| `onAccent` | `#1A140E` | Deep ink on dark-mode accent button |
| `accentSoft` | `#3A2A17` | Deep warm amber highlight wash |

**Semantic Annotation Tints (Full-Surface + 1dp Border + Crisp Vector Icon — NO Left Accent Stripes!):**
- **Note** (Sage): Light `#EAF4EE` / border `#C3DFCE` / ink `#22543D` | Dark `#1A2B22` / border `#2D4C3B` / ink `#7DD3A3`
- **Important** (Amber/Rust): Light `#FEF2E4` / border `#F3CFA4` / ink `#9A3412` | Dark `#322114` / border `#5B3A1E` / ink `#F4A962`
- **Question** (Editorial Blue): Light `#ECF3FB` / border `#C2D7EF` / ink `#1E4E79` | Dark `#192636` / border `#2B435E` / ink `#86BCEE`
- **Tip** (Botanical Olive): Light `#F2F5E8` / border `#D2DDB5` / ink `#3F5219` | Dark `#242A18` / border `#404C29` / ink `#B4CE7B`
- **Quote** (Mulberry): Light `#F7EEF2` / border `#DFC3CE` / ink `#6D2E46` | Dark `#2E1D25` / border `#523240` / ink `#E19BB6`

---

## Typography (Bundled Real Google Fonts TTFs)

1. **Display & Note Titles (`Newsreader` Serif):** Optical editorial serif — warm, literary, immediately distinguishable from generic apps.
   - `displayLarge` / Welcome & Screen Header: `Newsreader` Medium `30sp` / line-height `36sp`, letter-spacing `-0.4sp`
   - `headlineMedium` / Note Title: `Newsreader` SemiBold `26sp` / line-height `32sp`, letter-spacing `-0.3sp`
   - `titleLarge` / Heading 1 inside note: `Newsreader` SemiBold `22sp` / line-height `28sp`
   - `titleMedium` / Heading 2 & Card Titles: `Newsreader` Medium `18sp` / line-height `24sp`
2. **Body & Controls (`Plus Jakarta Sans`):** Warm humanist sans-serif for effortless phone reading.
   - `bodyLarge` / Note Body: `Plus Jakarta Sans` Regular `16sp` / line-height `25sp`
   - `bodyMedium` / Card Snippets & Secondary: `Plus Jakarta Sans` Regular `14sp` / line-height `21sp`
   - `labelLarge` / Buttons & Tabs: `Plus Jakarta Sans` SemiBold `14sp`
   - `labelSmall` / Timestamps & Pills: `Plus Jakarta Sans` Medium `12sp`
3. **Code Blocks ONLY (`JetBrains Mono`):** Used strictly inside AI-pasted code cards — never as decorative uppercase UI labels!

---

## Taste & UI/UX Pro Max Guardrails

- **Zero Technical Jargon for Users:** Plain, reassuring everyday copy (2–4 word buttons: *"New note"*, *"Import file"*, *"Paste formatted"*, *"Save recovery key"*, *"Skip for now"*). Never expose raw Markdown symbols (`#`, `**`, `|---`), crypto acronyms in onboarding copy, or developer jargon.
- **No Anti-Patterns:**
  - No emojis used as UI icons — consistent `Icons.Rounded.*` vector icons (18dp / 20dp / 24dp) with semantic `contentDescription`.
  - No one-sided vertical accent stripes on cards — use complete soft tinted surfaces + 1dp subtle full border + clean leading icon pill.
  - No eyebrow labels, no `01 / 02` decorative numbering, no purple/neon gradients, no nested cards, no decorative metrics.
- **Native Android Ergonomics:**
  - All interactive targets ≥ `48dp × 48dp`.
  - Edge-to-edge inset handling (`statusBarsPadding`, `navigationBarsPadding`, `imePadding`) so keyboard-open editing and bottom formatting bars never collide with OS chrome.
  - Smooth spring & eased transitions (`150–300ms`), respecting reduced-motion and dynamic system font scaling.
  - Generous `4/8/16/24dp` spacing rhythm, readable text measure (`maxWidth = 680.dp` centered on tablets/landscape).
