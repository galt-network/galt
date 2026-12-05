# Topics have their own table, linked many-to-many

**Status**: Accepted

## Context

Lessons, Modules and Curricula each stored their Topics in a `topics TEXT[]` column. Nothing stopped the same subject being saved as `Praxeology`, `praxeology` and ` praxeology `, so the Studio could not offer a reusable list and readers saw casing variants of one Topic. A free-text array also makes a case-insensitive search across all existing Topics impossible without scanning every content row.

## Decision

Topics live in `learn_topics`: a surrogate serial `id`, unique `name`, a check that the name equals its lower-case form and a check that it is 1 to 30 characters. Lessons, Modules and Curricula reach Topics through one link table per kind (`learn_lesson_topics`, `learn_module_topics`, `learn_curriculum_topics`), each with a composite primary key of item id and topic id. Deleting an item cascades to its link rows; deleting a Topic is never automatic. The array columns are dropped.

The domain model keeps `:topics` as a vector of lower-case names. Database adapters translate to and from the link tables, return names alphabetically, and save the row, missing Topic rows and links in one transaction. Topic text is normalised once, at the boundary: the Lesson and Learn-content form use cases normalise the submitted Topics, and the Topic search handler normalises the typed text and the chosen names. The adapters trust that normalised input: they do not trim, lower-case, deduplicate or reorder names, and the database query supplies the alphabetical order and the match limit.

## Considered Options

**Keep the array columns.** No migration and no joins, but the same Topic can be stored many times with different casing, suggestions would have to scan all content, and a database check cannot make array elements unique across rows. Rejected because the casing variants are the problem being fixed.

**Use the Topic name as the primary key.** It would remove the surrogate id and make the unique rule obvious, but renaming a Topic would rewrite every link and the name would leak into URLs and logs if it ever became an identifier. The surrogate id follows the other internal tables whose ids never appear in URLs. Rejected.

**One link table with a content-type column.** It would avoid three similar tables, but a composite foreign key cannot point at three different item tables without a polymorphic reference, so the database could not enforce referential integrity. Rejected.

## Consequences

- A migration creates the Topic and link tables, moves the existing labels into them (trimmed, lower-cased and deduplicated) and then drops the array columns. Its down migration rebuilds the arrays alphabetically.
- Saving Learn content writes Topic rows and links in the same transaction as the content row, so a failed save leaves no half-written Topics.
- Reads join the link tables and sort by Topic name; no caller has to normalise or order names.
- Searching Topics is a database query (`search-topics`) rather than a scan of content rows.
- Deleting a Topic is an explicit future action; deleting a Lesson, Module or Curriculum only removes its links.
- Lower-casing is ASCII-safe. Exotic letters may fold differently in the browser, the JVM and PostgreSQL; if a save ever fails the database check, Topic names will be restricted to plain letters, digits, spaces and hyphens.
