(ns galt.core.domain.use-cases.landing-page)

(defn landing-page-use-case
  [{:keys [count-users count-groups count-events
           list-recent-groups list-recent-posts list-recent-events
           find-groups-by-user]}
   {:keys [user-id]}]
  [:ok {:stats {:users (count-users)
                :groups (count-groups)
                :events (count-events)}
        :recent-groups (list-recent-groups {:limit 5})
        :recent-posts (list-recent-posts {:limit 5})
        :recent-events (list-recent-events {:limit 5})
        :my-groups (when user-id (find-groups-by-user user-id))}])
