# Learn Admin page spec

I want to start implementing the functionality related to the Learn /learn page. This is the first part and consists of implementing the Learn Admin page that allows adding, creating and updating the Lessons content, grouping lessons into modules and modules into curriculum. For the styling and layout follow the DESIGN.md on Google Stitch project 4874504084648683745
The flow starts on the "Learn Admin - Studio" screen.

The hierarchy and association between the units in Learn section is the following:
1. Individual Lessons can be created individually and can belong to Modules
2. Modules are associated with zero or more individual lessons. One Lesson can belong to one or more Module.
3. Curriculum are associated with zero or more modules. One Module can belong to more than one Curriculum

The Learn Admin page has 3 main sections: Lessons, Modules, Curriculum
Each section header has a button on the right to add a new
Lesson/Module/Curriculum that will take the user to a new page that allows them
to edit the data of the new entity created.
The edit buttons on each of these pages use the same form as the new page, just pre-filled with the edited lesson/module/curriculum data.


## 1. Lessons

Lists up to 5 lessons in the system and has pagination for when there are more.
The lessons list has the following columns: Lesson Title, Topics, Found in Modules, Media, Reward and Actions
Actions column are buttons with icons for the following: edit, preview, publish and delete
  - edit takes the user to `/admin/learn/lesson/:lesson-id/edit`
  - preview opens a page in new browser tab with
    `/admin/learn/lesson/:lesson-id/preview` that shows the lesson as it would
    look to the user (view defined on screen "Learn - View Lesson")
  - publish is a toggle button: when the lesson is already published (available)
    it unpublishes it. When it is not published, it opens a small modal dialogue
    that offers to set a future publication date and hour or to publish immediately
  - delete opens a confirmation modal dialog to confirm to delete the lesson

Each lesson has the following data associated with it:
1. Title
2. Topics
3. Content
4. Thumbnail (image file upload with preview)
5. Video (can be added by pasting a video URL or clicking a button to upload a video file)
5. Publish at date and time
6. Reward (in OBJ)

## 2. Modules

Lists 3 modules as cards in accordion element for when there are more.

Module has the following data associated with it:
1. Title
2. Summary
3. Topics (pre-filled with 3 most common topics of the lessons the module contains)
4. Content
5. Thumbnail
6. One or more lessons
7. Publish at date and time

The page for creating a new module is `/learn/admin/module/new` and for editing
module is `/learn/admin/module/:module-id/edit`. They share the same form (when
editing, it's pre-filled with the edited module's data).

## 3. Curriculum
Lists up to 5 curriculum in the system and has pagination for when there are more.

1. Title
2. Summary
3. Topics (pre-filled 3 most common topics of the modules the curriculum contains)
4. Content
5. Thumbnail
6. One or more modules
7. Publish at date and time


The page for creating a new module is `/learn/admin/curriculum/new` and for editing
module is `/learn/admin/curriculum/:curriculum-id/edit`. They share the same form (when
editing, it's pre-filled with the edited curriculum's data).
