(ns galt.users.domain.user-repository)

(def handle-conflict
  "Returned by a repository write that collided with another User's Handle.
  Adapters translate their storage-specific unique violation into this marker."
  ::handle-conflict)

(defprotocol UserRepository
  (add-user [this user])
  (update-user [this user-id attributes])
  (find-user-by-id [this id])
  (find-user-by-handle
    [this handle]
    [this handle exclude-user-id]
    "The User holding `handle`, compared case-insensitively; nil when free.
    Pass the edited User's id to ignore their own row.")
  (handle-available?
    [this handle]
    [this handle exclude-user-id]
    "True when no other User holds `handle`, compared case-insensitively.
    Pass the edited User's id to keep their own Handle available to them.")
  (find-users-by-name [this s] [this s group-id])
  (search-users-for-invitation
    [this group-id query]
    "Up to ten Users whose name or Handle matches `query` case-insensitively,
    excluding Members of `group-id` and deleted Users. An optional leading @
    is ignored, so @handle searches by Handle.")
  (list-users [this] [this params])
  (fuzzy-find-user [this s] [this s group-id]))
