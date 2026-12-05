# Design sync

The Learn design comes from Google Stitch project `4874504084648683745`
("CURRENT GALT Mobile Design System"), design system "Sovereign Unified",
version 2.1.0. The screens are the source of truth for the tokens and the page
chrome; this repository keeps a copy of the theme in
`resources/css/tailwind.css` and of the guidelines in `DESIGN.md`.

`DESIGN.md` is the Stitch design system text (`theme.designMd`) copied
verbatim. Do not hand-edit it; replace it with the text Stitch returns when the
design system moves to a new version.

## Screens

| Screen | Stitch id | Device |
| --- | --- | --- |
| Learn - View Lesson | `node_43e71c8d6cb541868b24e995322dc0fb` | Desktop |
| Learn - Curriculum & Modules | `node_fc489483c966449ebe70eb05d6d75b3d` | Desktop |
| Learn - Curriculum & Modules | `node_95feef5c15ca480d87f11fb161f09b54` | Mobile |
| Learn Admin - Studio | `node_ba925a49da314d04b8c21369443f9a30` | Desktop |
| Learn Admin - Edit Lesson | `node_77e29203665745018e67dc47449a5c11` | Desktop |

The public Learn pages and the admin Studio build on the same design system, so
a token change applies everywhere the tokens are used.

## Export

Export a screen from Stitch as HTML. The export contains the screen's inline
Tailwind config in a `tailwind.config` script block; the script reads that block
and does not need the Stitch API or network access.

## Run

Requires [babashka](https://babashka.org/) (`bb`).

```bash
bb scripts/design-sync.bb path/to/exported-screen.html > /tmp/screen-theme.css
```

The script prints a normalised `@theme static` block. Colours, spacing, fonts and
type sizes are sorted within their groups, generic font fallbacks are added, and
`rounded-full` is left at Tailwind's default (`9999px`). Exported HTML that came
from an older screen may still contain values that were later corrected; compare
values, not just the file order. The v2.1.0 tokens are headline-md `24px/32px`,
headline-sm `20px/28px`, radii `2px`/`4px`/`8px`, dark on-background
`#e5e1e4`, on-primary-fixed `#251a00`, on-secondary `#412d00`, and light
on-surface-variant `#44444a`.

## Diff

Compare the exported theme with the current tokens:

```bash
awk '/@theme static/{inside=1; next} inside && /^}/{exit} inside' \
  resources/css/tailwind.css | sort > /tmp/current-theme.css
sed '1d;$d' /tmp/screen-theme.css | sort > /tmp/exported-theme.css
diff -u /tmp/current-theme.css /tmp/exported-theme.css
```

Keep the light theme overrides and base styles in `resources/css/tailwind.css`;
the screens define only the dark values.

## Rebuild

Copy any changed values into the `@theme static` block and the `html.light`
overrides, replace `DESIGN.md` with the Stitch design system text, then rebuild
the stylesheet:

```bash
npm run css
```

`resources/public/css/tailwind.css` is generated and gitignored, so it is never
committed. Pages that add new utility classes need the same rebuild.
