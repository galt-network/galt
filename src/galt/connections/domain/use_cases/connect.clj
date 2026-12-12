(ns galt.connections.domain.use-cases.connect
  (:require
   [galt.connections.domain.entities.connection :as connection]))

(defn connect-use-case
  [{:keys [request-connection]} {:keys [requester-id addressee-id note]}]
  (cond
    (nil? requester-id)
    [:error nil {:error :unauthenticated}]

    (nil? addressee-id)
    [:error nil {:error :not-found}]

    (= requester-id addressee-id)
    [:error nil {:error :self-connection}]

    :else
    (if-let [note-error (connection/validate-note note)]
      [:error nil {:error note-error}]
      (if-let [connection (request-connection requester-id addressee-id
                                              (connection/normalize-note note))]
        [:ok {:connection connection
              :state (connection/state-for requester-id addressee-id connection)}
         nil]
        [:error nil {:error :connection-failed}]))))
