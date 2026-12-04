# Google Stitch usage tips

## Keeping the design system in sync

How to apply the three habits in your workflow

1. What to select and how to prompt:
For global visual rules (brand colors, light/dark mode palettes, fonts, type sizes, corner rounding, button styles): Select @Design System and ask to update the system and apply it across all screens.
For page-specific layout or content (moving sections, editing copy, adding a table or card): Select that specific screen. If you introduce a new visual pattern on that screen that you want to keep everywhere, follow up by asking to add it to @Design System.

2. Keeping light-mode and dark-mode pairs complete:
Whenever you add a new mode (like Parchment light mode) or change a background/accent color, ask to define every background and surface alongside its matching text color in that same mode. When a mode is missing its own text/"on" pairs, automated contrast checks will borrow or adjust colors to make text readable, which silently introduces unexpected shades.

3. Pruning unused roles and running quick alignment passes:
Prune early: When setting up or refreshing @Design System, ask to keep only the color roles and text styles your screens actually use and drop leftover template roles. A lean system makes it immediately obvious when an off-system color sneaks in.
Quick alignment pass: After any major theme, mode, or multi-screen layout change, ask for a quick check to confirm @Design System and all screens still match before building new screens on top.
