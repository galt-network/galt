# Learn content lives in the database, many-to-many

**Status**: Accepted

## Context

Learn content currently lives in a hand-written static curriculum file: one implicit Curriculum, three numbered Modules and nine Lessons. Every content change is therefore a code change and a deploy, and the earlier language of one Curriculum with numbered Modules fixes each Lesson to a single position in a single path.

## Decision

Learn content is stored in the database as **Lessons**, **Modules** and **Curricula**, authored in the **Learn Studio**. A Lesson can belong to many Modules and a Module to many Curricula; each grouping keeps its own order. Storing the content removes the deploy from editing it, and the many-to-many links stop one learning path from dictating the model.

## Considered Options

**Keep the static curriculum file.** No schema and no admin surface, and the public pages keep working unchanged, but every edit still needs a developer, a commit and a deploy, and sharing a Lesson between paths means duplicating it. Rejected because authoring without a deploy is the point of the work.

**A single Curriculum with numbered Modules.** Closest to the earlier language and simplest to present, but numbering binds each Module to one Curriculum and leaves no honest representation for a second one. Rejected.

**One-to-many grouping.** A Lesson belongs to exactly one Module and a Module to exactly one Curriculum. Simpler links and moves, but a Lesson cannot appear in two paths without a copy that then drifts. Rejected.

## Consequences

- The content model becomes database tables, created by migrations.
- Authoring needs admin access: only admins may open the Studio or write content.
- Publishing times decide whether content is a **Draft**, **Scheduled** or **Published**; no background job flips the state.
- Public Learn reads published database content in three independent views (Lessons, Modules, Curriculums), each filterable by Topic. The static curriculum file is gone.
- Deleting a Module or Curriculum removes only the grouping, never the Lessons or Modules inside it.
- A Lesson's public address is `/learn/:lesson-slug`; Modules have no Slug, so they are not part of the address.
