(ns galt.users.domain.use-cases.search-users)

(defn search-users-use-case
  [{:keys [list-users find-groups-by-user locations-by-id]} {:keys [query offset group-id]}]
  (let [users (list-users {:query query :group-id group-id :offset offset})]
    [:ok {:users users
          :locations (reduce (fn [acc loc] (assoc acc (:id loc) loc))
                             {}
                             (locations-by-id (map :location-id users)))
          :groups (reduce (fn [acc u] ; FIXME refactor to avoid N+1
                            (assoc acc (:id u) (find-groups-by-user (:id u))))
                          {}
                          users)}]))
