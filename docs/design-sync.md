# Design sync

The Learn design comes from Google Stitch project `4874504084648683745`. The
screens are the source of truth for the tokens and the page chrome; this
repository keeps a copy in `resources/css/tailwind.css` and `DESIGN.md`.

## Screens

| Screen | Stitch id |
| --- | --- |
| Learn Admin - Studio | `node_ba925a49da314d04b8c21369443f9a30` |
| Learn Admin - Edit Lesson | `node_77e29203665745018e67dc47449a5c11` |

Both are admin screens. The public Learn pages use the same design system.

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
`rounded-full` is left at Tailwind's default. Exported HTML that came from an
older screen may still contain values that were later corrected; compare values,
not just the file order.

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

Copy any changed values into the `@theme static` block, update the token tables
in `DESIGN.md`, then rebuild the stylesheet:

```bash
npm run css
```

`resources/public/css/tailwind.css` is generated and gitignored, so it is never
committed. Pages that add new utility classes need the same rebuild.
