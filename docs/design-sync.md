# Design sync

The design comes from Google Stitch project `1945757250776089901`
("Duplicate of CURRENT GALT Mobile Design System"), design system "Sovereign
Unified (Titanium & Cyan-Gold / Ice Slate Light)", version 3.0.0. The screens are
the source of truth for the tokens and the page chrome; this repository keeps a
copy of the theme in `resources/css/tailwind.css` and of the guidelines in
`DESIGN.md`.

`DESIGN.md` is the Stitch design system text (`theme.designMd`) copied
verbatim. Do not hand-edit it; replace it with the text Stitch returns when the
design system moves to a new version.

## Screens

| Screen | Page | Stitch id | Device |
| --- | --- | --- | --- |
| GALT - Landing Page | `/` | `node_12787908339564535889` | Desktop |
| Connect | `/connect` | `node_187577244846381506` | Desktop, responsive |
| Learn - View Lesson | `/learn/:lesson-slug` | `node_43e71c8d6cb541868b24e995322dc0fb` | Desktop |
| Learn - Curriculum & Modules | `/learn` | `node_fc489483c966449ebe70eb05d6d75b3d` | Desktop |
| Learn - Curriculum & Modules | `/learn` | `node_95feef5c15ca480d87f11fb161f09b54` | Mobile |
| Learn Admin - Studio | `/learn/admin` | `node_ba925a49da314d04b8c21369443f9a30` | Desktop |
| Learn Admin - Edit Lesson | `/learn/admin/lesson/new`, `/learn/admin/lesson/:id/edit` | `node_77e29203665745018e67dc47449a5c11` | Desktop |
| Auth - Login Selection | `/login` | `node_17232595122936807151` | Desktop |
| Auth - Lightning Login | `/login/lightning` | `node_1763374069748573056` | Desktop |
| Auth - Nostr Login | `/login/nostr` | `node_3769552272554384996` | Desktop |
| Auth - Login Success | `/login/success` | `node_2731526162487790153` | Desktop |
| Auth - Profile Completion | `/users/me/edit` | `node_300966292116807460` | Desktop |
| Settings - Linked Identities | `/users/me/identities` | `node_16262397092023956718` | Desktop |

Every page on the new layout builds on the same design system, so a token change
applies everywhere the tokens are used. Some v3.0.0 screens still contain
obsidian and parchment hex values from the previous version; use the tokens, not
those values.

## Export

Export a screen from Stitch as HTML. The export contains the screen's inline
Tailwind config (`globalThis.tailwind.config = {...}` in a `tailwind-config`
script block); the script reads that block and does not need the Stitch API or
network access.

## Run

Requires [babashka](https://babashka.org/) (`bb`).

```bash
bb scripts/design-sync.bb path/to/exported-screen.html > /tmp/screen-theme.css
```

The script prints a normalised `@theme static` block with the dark values.
Colours, spacing, fonts and type sizes are sorted within their groups, generic
font fallbacks are added, and `rounded-full` is left at Tailwind's default
(`9999px`). The light palette arrives as `light-*` colours; the script leaves
them out, and they go into the `html.light` block from `colors.light` in the
`DESIGN.md` front matter. The v3.0.0 tokens are the four font aliases `display`
and `headline` (Playfair Display), `body` (Plus Jakarta Sans) and `label`
(JetBrains Mono), dark secondary `#38bdf8`, on-background `#eef2f7`,
on-primary-fixed `#251a00`, on-secondary `#002b3d`, light primary `#d97706`,
on-surface-variant `#334155`, on-primary `#2A2A2A`, and the `label-xs` type
style (12px/16px, weight 600, letter spacing 0.06em).

## Diff

Compare the exported theme with the current tokens:

```bash
awk '/@theme static/{inside=1; next} inside && /^}/{exit} inside' \
  resources/css/tailwind.css | sort > /tmp/current-theme.css
sed '1d;$d' /tmp/screen-theme.css | sort > /tmp/exported-theme.css
diff -u /tmp/current-theme.css /tmp/exported-theme.css
```

Radii and spacing are kept in rem in this repository, so they show up in the diff
as pixel values.

## Rebuild

Copy any changed values into the `@theme static` block and the `html.light`
overrides, replace `DESIGN.md` with the Stitch design system text, then rebuild
the stylesheet:

```bash
npm run css
```

Keep the light theme overrides, the canvas and frosted-surface recipes and the
base styles in `resources/css/tailwind.css`; the screens carry the light palette
and the recipes as `!important` overrides inside each screen.

`resources/public/css/tailwind.css` is generated and gitignored, so it is never
committed. Pages that add new utility classes need the same rebuild.
