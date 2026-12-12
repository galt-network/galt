(ns galt.connections.domain.use-cases.show-connection
  (:require
   [galt.connections.domain.entities.connection :as connection]))

(defn show-connection-use-case
  [{:keys [find-connection]} {:keys [viewer-id profile-user-id]}]
  (if (nil? profile-user-id)
    [:error nil {:error :not-found}]
    (let [connection (when (and viewer-id
                                 (not= viewer-id profile-user-id))
                       (find-connection viewer-id profile-user-id))]
      [:ok {:state (connection/state-for viewer-id profile-user-id connection)
            :connection connection}
       nil])))
