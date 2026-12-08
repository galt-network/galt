(ns galt.groups.domain.use-cases.delete-group)

(defn delete-group-use-case
  [{:keys [delete-group]} {:keys [_deletor-id group-id]}]
  ; TODO check that the user is allowed to delete group
  (delete-group group-id))
