(ns galt.groups.domain.use-cases.new-group)

(defn new-group-use-case
  [{:keys [find-user-by-id]} {:keys [user-id]}]
  (let [user (find-user-by-id user-id)]
    (if (nil? user)
      [:error "Must be a signed-in user to create groups"]
      [:ok user])))
