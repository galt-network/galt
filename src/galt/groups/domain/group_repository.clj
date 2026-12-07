(ns galt.groups.domain.group-repository)

(defprotocol GroupRepository
  (add-group [this creator-id group])
  (find-group-by-id [this group-id])
  (update-group [this group])
  (add-user-to-group [this group-id user-id role])
  (find-groups-by-user [this user-id])
  (list-users [this group-id params])
  (list-groups [this params])
  (count-groups [this])
  (list-recent-groups [this params])
  (find-membership-by-user [this group-id user-id])
  (delete-group [this group-id]))
