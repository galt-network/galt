(ns galt.connections.domain.use-cases.deny
  (:require
   [galt.connections.domain.entities.connection :as connection]))

(defn deny-connection-use-case
  [{:keys [deny-connection]} {:keys [viewer-id requester-id]}]
  (cond
    (nil? viewer-id)
    [:error nil {:error :unauthenticated}]

    (nil? requester-id)
    [:error nil {:error :not-found}]

    (= viewer-id requester-id)
    [:error nil {:error :self-connection}]

    :else
    (if-let [connection (deny-connection requester-id viewer-id)]
      [:ok {:denied connection
            :state (connection/state-for viewer-id requester-id nil)}
       nil]
      [:error nil {:error :not-addressee}])))
