(ns galt.groups.domain.use-cases.show-group)

(defn show-group-use-case
  [{:keys [find-group-by-id
           find-location-by-id
           list-posts
           list-users]}
   {:keys [group-id]}]
  (let [group (find-group-by-id group-id)
        location (find-location-by-id (:location-id group))
        users (list-users group-id {:limit 5})
        posts (list-posts {:group-id group-id})]
    [:ok {:group group :location location :users users :posts posts}]))
