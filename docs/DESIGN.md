# Cruise Tunisie — Design system

Night drive, instrument panel, taillights. Navy carries the mood, red carries the action. Flat surfaces, hairlines,
cut corners. One bold element (the route line); everything else stays quiet.

## 1. Color tokens
Layouts use theme attributes only (`?attr/...`), never `@color/...` or hex values.

| Role (attribute) | Dark (default) | Light | Use |
|---|---|---|---|
| `android:colorBackground` | #0A1428 | #F3F6FB | Screen background |
| `colorSurface` | #101D36 | #FFFFFF | Cards, sheets, bottom nav |
| `colorSurfaceRaised` (custom) | #182A4A | #E6ECF5 | Snackbar, dialogs, nested panel, avatar placeholder |
| `colorOutline` | #24375C | #C9D3E3 | Field and ghost button strokes |
| `colorOutlineVariant` | #1B2C4D | #DDE4EF | Card strokes, dividers, progress track |
| `colorOnSurface` | #EEF2F8 | #0F1B33 | Primary text, active icons |
| `colorTextSecondary` (custom) | #9AA8C2 | #4A5A78 | Secondary text, inactive icons (= `colorOnSurfaceVariant`) |
| `colorPrimary` | #E10600 | #D10500 | Brand red: primary buttons, focus, active tab bar, links |
| `colorOnPrimary` | #FFFFFF | #FFFFFF | Text on red |
| `colorPrimaryContainer` / on | #3A0F18 / #FFB4A8 | #FBE1DD / #5A0A0A | Selected chip, SORTIE tag text |
| `colorSecondary` | #8FB0E8 | #0F2347 (navy) | Section headers in light theme, secondary emphasis |
| `colorError` | #FF5A5F | #C8242B | Errors only |
| `colorAccentAmber` (custom) | #F2A33A | #B86E00 | Stops/waypoints, countdowns, timers, "il y a X min" |
| `colorCarMeet` (custom) | #5AA9FF | #1F6FD1 | Car meet pin and tag |
| `colorSuccess` (custom) | #3CCB8C | #15895A | Accepted, synced, confirmed |

Fixed colors (drawables, code): `cruise_red` (#E10600, notification accent), `tag_sortie` (red), `tag_carmeet` (blue),
`cruise_red_pressed` (#B30500). Red pressed state is built into `Widget.Cruise.Button`.

Rules: amber, blue and green carry meaning, never decoration. Red appears at most once or twice per screen
(one primary action + the active tab). No gradients except the splash taillight streak.

## 2. Typography
- Display / titles / numbers: **Saira Semi Condensed** (SemiBold 600, Bold 700).
- Body / UI: **Albert Sans** (Regular 400, Medium 500).
- Google downloadable fonts (`res/font/*.xml`, certs in `values/font_certs.xml`, preloaded through
  `values/preloaded_fonts.xml`). Without Play services the system sans-serif is used automatically.

| Appearance | Font | Size / line (sp) | Use |
|---|---|---|---|
| `TextAppearance.Cruise.Display` | Saira Bold | 34/40 | Splash, hero numbers |
| `TextAppearance.Cruise.Headline` | Saira SemiBold | 26/32 | Screen titles |
| `TextAppearance.Cruise.Title` | Saira SemiBold | 20/26 | Card titles, toolbar, dialog title |
| `TextAppearance.Cruise.Subtitle` | Albert Medium | 16/22 | List primary line, section heads |
| `TextAppearance.Cruise.Body` | Albert Regular | 15/22 | Paragraphs, messages, inputs |
| `TextAppearance.Cruise.Label` | Albert Medium | 13/18 | Chips, small buttons, meta labels |
| `TextAppearance.Cruise.Caption` | Albert Regular | 12/16 | Timestamps, helper text, tags |
| `TextAppearance.Cruise.Number` (.Large 34, .Small 16) | Saira Bold, `tnum` | 26/32 | Countdown, stopwatch, km, counters |
| `TextAppearance.Cruise.Button` | Albert Medium | 16/20 | Buttons |

Theme maps the Material slots (`?attr/textAppearanceHeadlineSmall`, `...TitleLarge`, `...BodyMedium`, ...) to these.
Sentence case everywhere. `textAllCaps` is false on every component. No tracked all-caps eyebrow labels.

## 3. Shape hierarchy (signature: the chamfer)
| Shape | Geometry | Components |
|---|---|---|
| `ShapeAppearance.Cruise.Panel` | rounded 6dp, **top-end corner cut 14dp** | Cards, dialogs, large surfaces |
| `ShapeAppearance.Cruise.Badge` | all corners cut 8dp (octagon) | Primary/ghost buttons, FAB |
| `ShapeAppearance.Cruise.Field` | rounded 6dp | Text fields, menus |
| `ShapeAppearance.Cruise.Chip` | rounded 4dp | Chips, tags, snackbar, text button |
| `ShapeAppearance.Cruise.Sheet` | top corners cut 18dp | Bottom sheets |
| `ShapeAppearance.Cruise.Avatar` | circle | Avatars (`Widget.Cruise.Avatar` on ShapeableImageView) |

## 4. Signature: the route line (event cards only)
The left edge of every event card encodes the event type in a 24dp rail (`@dimen/route_rail_width`):
- **SORTIE**: vertical red line `@drawable/route_line_segment` (3dp wide, full card height), one amber
  `@drawable/route_stop_dot` (8dp) per waypoint spaced along it, and `@drawable/route_end_ring` (12dp hollow red ring)
  at the bottom for the destination.
- **CAR_MEET**: a single `@drawable/meet_pin` (blue, 16x20dp) aligned with the title. No line.
Splash only: `@drawable/taillight_streak` (2dp red gradient) or `Widget.Cruise.LinearProgress.Streak`. Use it once.

## 5. Components (styles.xml) — most are theme defaults, no `style=` needed
| Style | Default via | Notes |
|---|---|---|
| `Widget.Cruise.Button` | `materialButtonStyle` | Filled red, 52dp min height, chamfer |
| `Widget.Cruise.Button.Ghost` | `materialButtonOutlinedStyle` | Outlined, on-surface text |
| `Widget.Cruise.Button.Text` | `borderlessButtonStyle` | Red text, for tertiary actions and dialogs |
| `Widget.Cruise.Fab` / `.Fab.Extended` | FAB styles | Red octagon |
| `Widget.Cruise.Card` | `materialCardViewStyle` | Surface, 1dp `colorOutlineVariant`, no shadow, panel shape |
| `Widget.Cruise.Card.Raised` | explicit | `colorSurfaceRaised`, for highlighted/nested content |
| `Widget.Cruise.TextInputLayout` | `textInputStyle` | Outlined, red stroke + hint when focused |
| `Widget.Cruise.TextInputLayout.Dropdown` | explicit | Exposed dropdown menu |
| `Widget.Cruise.Chip.Filter` | `chipStyle` | 4dp, checked = red container |
| `Widget.Cruise.Chip.Tag.Sortie` / `.CarMeet` | explicit | Small read-only tags, 16% tint background |
| `Widget.Cruise.Toolbar` | `toolbarStyle` | Transparent, Saira title |
| `Widget.Cruise.LinearProgress` | theme | Red on outline track, 4dp, no stop dot |
| `Widget.Cruise.LinearProgress.Streak` | explicit | 2dp indeterminate, splash only |
| `Widget.Cruise.CircularProgress` | theme | Red, 36dp, 3dp track |
| `Widget.Cruise.BottomNav` | `bottomNavigationStyle` | No M3 pill. Surface + 1dp top hairline; inactive = secondary, active = on-surface + 3dp red bar on the top edge (`bg_nav_item`) |
| `Widget.Cruise.Snackbar` (+ `.Text`, `.Action`) | theme | `colorSurfaceRaised`, red action |
| `Widget.Cruise.BottomSheet` | `bottomSheetDialogTheme` | Cut top corners; handle `@drawable/bg_sheet_handle` |
| `ThemeOverlay.Cruise.AlertDialog` | `materialAlertDialogTheme` | Panel shape, raised surface |

Other drawables: `bg_divider` (1dp hairline). Icons: outlined 1.8dp strokes, round caps, 24dp, tinted by
`colorControlNormal`; the forum icon reuses the cut corner.

## 6. Spacing and layout
- Scale: `space_4/8/12/16/24/32/48`. Screen gutter: `@dimen/screen_gutter` (20dp) left/right.
- Card inner padding 16dp; gap between cards 12dp; section gap 24dp.
- Lists: rows separated by hairlines or 12dp gaps, not both.
- Avatars: `avatar_small` 32, `avatar_medium` 44, `avatar_large` 88.
- Touch targets ≥ 48dp. Primary action at the bottom of forms, full width.

## 7. Meta text
Write meta information as separate views or as natural French phrases ("Départ à 19:30, 42 km"), never joined with
middle dots or pipes. Relative times ("il y a 5 min") in `colorAccentAmber` only when time matters (live, countdown);
otherwise `colorTextSecondary`.

## 8. Do / don't
Do
- Use `?attr/` colors and `@style/TextAppearance.Cruise.*`; let theme defaults style components.
- Keep surfaces flat: hierarchy comes from surface steps (background → surface → raised) and hairlines.
- Spend boldness on the route line and the red primary action only.
- Use tabular numbers (`TextAppearance.Cruise.Number`) for anything that ticks.

Don't
- No hard-coded colors, sizes or text in layouts.
- No purple/indigo gradients, glassmorphism, blur, glow or neon.
- No emoji, no arrow glyphs appended to buttons, no middle-dot meta strings.
- No all-caps tracked labels; no big uniform radius with soft grey shadows.
- No second accent color for decoration; amber, blue and green always mean something.
