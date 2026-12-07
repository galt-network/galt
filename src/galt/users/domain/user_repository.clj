(ns galt.users.domain.user-repository)

(defprotocol UserRepository
  (add-user [this user])
  (update-user [this user-id attributes])
  (find-user-by-id [this id])
  (find-user-by-pub-key [this pub-key])
  (find-users-by-name [this s] [this s group-id])
  (list-users [this] [this params])
  (fuzzy-find-user [this s] [this s group-id])
  (count-users [this]))
