# Pen Battery Design System

## Mode and direction

Pen Battery is an **Operate** surface: the user opens it to read one value, understand whether it
is live, and inspect history. The interface uses Material 3 Expressive as a native Android system,
not as decoration.

The visual world is **Mineral Paper / Botanical Gauge**:

- warm-neutral mineral surfaces hold the content;
- botanical ink carries text and structure;
- lime is energy, current selection and primary action;
- teal is historical measurement, connected data and the live-cell token;
- amber/red appear only through the battery-level scale and error semantics.

Do not tint every surface lime, scatter multiple accents as decoration, or reintroduce
hand-drawn battery silhouettes. The percentage meter is the official Material 3
`CircularWavyProgressIndicator`.

## Color roles

| Role | Light | Dark |
|---|---|---|
| Canvas | `#F4F5EF` | `#101512` |
| Surface | `#FCFCF8` | `#151C18` |
| Panel / container low | `#EDF0E7` | `#1B2520` |
| Ink / on-surface | `#1A211B` | `#E6ECE5` |
| Muted ink | `#4B574D` | `#B9C8BD` |
| Primary / action | `#3F6500` | `#B8E86B` |
| Primary container | `#D8F58B` | `#364F00` |
| Measurement teal | `#00696A` | `#64D8D1` |
| Measurement container | `#B1EFEA` | `#004F4E` |
| Outline | `#758078` | `#89998D` |

The hero card may blend a small amount of the current energy color into `heroBase`; the gauge arc
and low-battery warning carry the saturated energy color. Text and controls never rely on that
tint for contrast.

## Typography and shape

- Platform sans; body uses the user's font scale. Display numerals use tabular figures.
- Display values are large but bounded by the container; 200% font scale switches rows to vertical
  layouts instead of clipping.
- Shapes follow the Material theme scale: 10 / 14 / 22 / 30 / 38dp. Hero corners may be
  intentionally asymmetric; routine cards stay quiet.
- Touch targets are at least 48dp. Selected navigation and destructive confirmation remain
  available to TalkBack and keyboard users.

## Motion

- `MaterialExpressiveTheme` provides `MotionScheme.expressive()`.
- The charge arc animates through `ProgressIndicatorDefaults.ProgressAnimationSpec`.
- Wavy amplitude is intentionally reduced to `0.28` and the stroke is 12dp so the meter reads as a
  stable instrument, not a busy loading spinner.
- Page changes use restrained cross-fades. No looping decorative motion, parallax, or scroll reveal.

## Layout

- Compact width: floating bottom navigation bar.
- Medium/expanded width (720dp+): left navigation rail inside a rounded surface.
- Battery page: instrument hero first, then two contextual statistic panels and source note.
- History page: overview → 30-day trend → details, all in one lazy scroll container.
- About page: app identity → device → data source → notes. Secondary actions are outlined, not
  saturated accent bars.

## Logo and app icon

Selected direction: **02 Mineral Paper** — a diagonal pine stylus carrying a battery-shaped recess
with one lime charge block, on a warm paper field with two quiet botanical lime discs.

- The icon must read as **stylus + battery level** before it reads as a brand letter or abstract mark.
- **Adaptive background:** paper `#F4F1E8` with pale-lime `#E2F0BF` and disc-lime `#D3ED91` tonal
  discs; the foreground repeats the same pine `#153A2E`, deep-pine `#102B22` battery recess and
  charge-lime `#C9EE78` fill in the central 66dp safe circle (`0.92` optical fit).
- **Monochrome layer:** the battery window becomes a cut-out and the lime charge block remains a
  positive island, so themed icons preserve the same reading.
- **In-app identity:** `ic_brand_mark.xml` is a self-contained Mineral Paper badge for the rail and
  About screen. Never reuse the adaptive foreground at UI sizes or tint it against arbitrary
  containers.
- Keep the mark flat: no gradients, shadows, extra battery cells, lightning bolts or letter marks.

## Review gate

Any visual change must be rendered at phone and tablet widths in light and dark themes before it is
reported complete. Check:

1. the primary value is readable before secondary decoration;
2. gauge/card proportions look like a real instrument rather than a stretched icon;
3. color is confined to its semantic role;
4. large text, RTL and missing data do not clip or mislead;
5. the implementation uses official components where one already owns the semantics.

See the rendered evidence in the project review workspace for the 2.10 redesign.
