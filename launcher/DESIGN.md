# Design rules

These are the rules the launcher follows, so new pieces match the old ones. The code versions of the
numbers live in `app/src/main/java/com/gathin/tvhome/Ui.java`.

## The picture comes first

The wallpaper is the main thing on screen. Text sits directly on it and picks white or near-black from
what is behind it. Nothing gets a box unless it is something you act on.

## Glass

Everything you act on is clear glass, drawn by `Frost.java`:

- the wallpaper shows through, lightly softened, with its colours boosted
- each piece magnifies what is behind it, and more so in a band along its edge
- a hairline rim, bright at the upper left and lower right
- light under the top edge, shade at the bottom
- tint that deepens only over a bright wallpaper

Glass that sits on glass (a module on the sheet) is the same thing again, lighter.

## Focus

Focus is light, never a white fill: a pool of colour low inside the glass, the whole rim lit, and a
small growth (3 to 8 percent). The dock tray shows the same idea at a larger scale: the focused app's
own colour pools under it. Text stays white.

## Colour

Apple's system colours, dark-appearance values, used sparingly. Symbols are white on glass. Colour
means one of two things: this control is on, or this thing has focus. Each colour keeps one meaning:

| Colour | Meaning |
|---|---|
| Indigo | Sleep, time |
| Orange | Night dim (warmth) |
| Purple | Quiet (focus) |
| Teal | Wallpaper, appearance |
| Cyan | Weather, place, clocks |
| Green | News choices that are switched on |
| Blue | Default focus light; the home screen itself |
| Amber text | A weather warning |

No coloured badges behind symbols. That style reads as another platform.

## Shape

One corner proportion. App tiles are 14dp. Anything that contains another shape uses the inner radius
plus the gap between them, so nested corners run parallel: the dock tray is 14 + 13 = 27dp. Buttons
and option rows are capsules. Side sheets are attached to their edge and rounded only on the free side.

## Where things live

- Right edge: the Control Center sheet. Things you set.
- Left edge: the Today page. Things you glance at.
- Each slides straight in from its edge with no fade, and the apps drift toward the opposite side and
  clear out of the way.
- OK does the obvious thing; holding OK opens the options. Back steps back one level.
- Shortcuts that only leave the launcher (Wi-Fi, Settings) are small round buttons, not full modules.
- Everything adjustable about weather, clocks and news is on one Customize page, under headings.

## Motion

Focus changes 130 ms. A sheet slides in over 320 ms, decelerating, and out over 240 ms, accelerating.
The edit-mode sway is about half a degree over 1.4 s.

## Icons

Material Symbols, Rounded, filled (Apache 2.0), in white. Fire TV remote buttons are drawn in code in
`Glyph.java` so hints show the actual button.
