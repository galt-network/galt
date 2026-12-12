(ns galt.connections.domain.use-cases.accept
  (:require
   [galt.connections.domain.entities.connection :as connection]))

(defn accept-connection-use-case
  [{:keys [accept-connection]} {:keys [viewer-id requester-id]}]
  (cond
    (nil? viewer-id)
    [:error nil {:error :unauthenticated}]

    (nil? requester-id)
    [:error nil {:error :not-found}]

    (= viewer-id requester-id)
    [:error nil {:error :self-connection}]

    :else
    (if-let [connection (accept-connection requester-id viewer-id)]
      [:ok {:connection connection
            :state (connection/state-for viewer-id requester-id connection)}
       nil]
      [:error nil {:error :not-addressee}])))
