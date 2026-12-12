(ns galt.groups.domain.group-repository)

(defprotocol GroupRepository
  (add-group [this creator-id group])
  (find-group-by-id [this group-id])
  (update-group [this group])
  (add-user-to-group
    [this group-id user-id role]
    "Add the User with `role` unless they are already a Member. A repeated add
    leaves an existing role unchanged.")
  (remove-user-from-group
    [this group-id user-id]
    "Remove the User's membership of the Group, if any.")
  (find-groups-by-user [this user-id])
  (list-user-groups
    [this params]
    "A page of the Groups `:user-id` is a Member of, with the User's :role,
    SQL-computed :members and a :mutual? flag when `:viewer-id` is another
    signed-in User. Supports :query over the Group name and role, :common-only?
    for shared Groups and :offset/:limit.")
  (count-user-groups
    [this params]
    "The number of Groups matching the same filters as list-user-groups
    (without pagination).")
  (list-members
    [this group-id]
    "Every Member of the Group with the Group role they hold, ordered Founder
    first, then Admin, then Member, and by name within each role.")
  (list-users [this group-id params])
  (list-groups
    [this params]
    "Groups matching :query, :name, :founder-id or :user-id. Soft-deleted
    Groups are hidden unless :include-deleted? is true, as create and update
    validation require.")
  (find-membership-by-user [this group-id user-id])
  (set-group-deleted-at
    [this group-id deleted-at]
    "Stores the Group's soft-deletion time and returns the re-read Group.
    A nil `deleted-at` reestablishes the Group. Group rows are never
    hard-deleted, so their Events and Memberships survive."))
