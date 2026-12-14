(ns galt.connections.adapters.handlers
  (:require
   [galt.connections.adapters.presentation :as presentation]
   [galt.connections.adapters.presentation.connection-requests :as requests-presentation]
   [galt.connections.adapters.view-models :as view-models]
   [galt.connections.domain.entities.connection :as connection]
   [galt.core.adapters.sse-helpers :refer [with-sse]]
   [galt.core.adapters.url-helpers :refer [route-url]]
   [galt.core.infrastructure.web.helpers :refer [get-signals]]
   [galt.shared.translation :as translation]
   [starfederation.datastar.clojure.api :as d*]))

(def ^:private people-limit 6)
(def ^:private requests-limit 3)

(defn- ->long
  [value]
  (cond
    (number? value) (long value)
    (string? value) (parse-long value)
    :else nil))

(defn- profile-url
  [deps user-id]
  (route-url (:link-for-route deps) :users/by-id
             {:id user-id} (str "/users/" user-id)))

(defn- my-profile-url
  [deps]
  (route-url (:link-for-route deps) :users/me {} "/users/me"))

(def ^:private errors
  {:unauthenticated {:status 401 :key :connections/err-unauthenticated}
   :bad-request {:status 400 :key :connections/err-bad-request}
   :self-connection {:status 403 :key :connections/err-self-connection}
   :not-found {:status 404 :key :connections/err-not-found}
   :not-addressee {:status 403 :key :connections/err-not-addressee}
   :note-required {:status 400 :key :connections/err-note-required}
   :note-too-short {:status 400
                    :key :connections/err-note-too-short
                    :args [connection/min-note-length]}
   :note-too-long {:status 400
                   :key :connections/err-note-too-long
                   :args [connection/max-note-length]}
   :connection-failed {:status 409 :key :connections/err-connection-failed}})

(def ^:private note-errors
  #{:note-required :note-too-short :note-too-long})

(defn- error-message
  [deps req error]
  (let [t (translation/translator-fn (:translator deps) (:locale req))
        {:keys [key args]} (get errors error)]
    (if key
      (apply t key args)
      (t :connections/err-generic))))

(defn- failure
  [deps req error]
  (let [status (get-in errors [error :status] 400)
        message (error-message deps req error)]
    (if (d*/datastar-request? req)
      (with-sse req
        (fn [send!]
          (send! :signals {:notificationVisible true
                           :notificationText message
                           :notificationIsDanger true})))
      {:status status
       :headers {"content-type" "text/plain; charset=utf-8"}
       :body message})))

(defn- connect-failure
  [deps req error]
  (if (and (d*/datastar-request? req) (contains? note-errors error))
    (with-sse req
      (fn [send!]
        (send! :signals {:connectNoteError (error-message deps req error)})))
    (failure deps req error)))

(defn- find-owner
  [deps owner-id]
  (if-let [find-user-by-id (:find-user-by-id deps)]
    (find-user-by-id owner-id)
    ::unknown))

(defn- owner-missing?
  [deps owner-id]
  (nil? (find-owner deps owner-id)))

(defn- action-ids
  [req]
  (let [viewer-id (get-in req [:session :user-id])
        owner-id (parse-uuid (str (get-in req [:path-params :id])))]
    (cond
      (nil? viewer-id) {:error :unauthenticated}
      (nil? owner-id) {:error :bad-request}
      (= viewer-id owner-id) {:error :self-connection}
      :else {:viewer-id viewer-id :owner-id owner-id})))

(defn- signals-of
  [req]
  (when (d*/datastar-request? req)
    (try
      (get-signals req)
      (catch Exception _ nil))))

(defn- signal
  [signals & keys]
  (some (fn [k]
          (when (contains? signals k)
            (get signals k)))
        keys))

(defn- request-signal
  [req & keys]
  (apply signal (or (signals-of req) {}) keys))

(defn- people-query
  [req]
  (or (request-signal req :connectionsQuery :connections-query :query)
      (get-in req [:query-params "query"])
      (get-in req [:params :query])
      ""))

(defn- people-offset
  [req]
  (or (->long (request-signal req :connectionsOffset :connections-offset :offset))
      (->long (get-in req [:query-params "offset"]))
      (->long (get-in req [:params :offset]))
      0))

(defn- people-common-only?
  [req]
  (let [value (or (request-signal req :connectionsCommonOnly :connections-common-only
                                  :common-only)
                  (get-in req [:query-params "common-only"])
                  (get-in req [:params :common-only]))]
    (or (true? value) (= "true" value) (= "1" value))))

(defn- patch-mode
  [req]
  (or (get-in req [:query-params "patch-mode"])
      (get-in req [:params :patch-mode])
      "inner"))

(defn- banner-model
  [deps req viewer-id owner-id connection]
  (view-models/banner-view-model
   {:viewer-id viewer-id
    :profile-user-id owner-id
    :connection connection
    :translator (:translator deps)
    :locale (:locale req)
    :link-for-route (:link-for-route deps)}))

(defn- people-model
  [deps req {:keys [owner-id viewer-id query offset common-only?]}]
  (let [[status result] ((:list-people-use-case deps)
                         {:profile-user-id owner-id
                          :viewer-id viewer-id
                          :query query
                          :offset offset
                          :limit people-limit
                          :common-only? common-only?})]
    (when (= :ok status)
      (view-models/people-view-model
       {:owner-id owner-id
        :viewer-id viewer-id
        :result result
        :asset-url (:asset-url deps)
        :translator (:translator deps)
        :locale (:locale req)
        :link-for-route (:link-for-route deps)}))))

(defn- send-people-patch!
  [send! model patch-mode]
  (if (= "append" patch-mode)
    (do
      (send! :html (map presentation/person-card (:people model))
             {:selector "#connections-people-grid"
              :patch-mode "append"})
      (send! :html (:summary model)
             {:selector "#connections-people-summary"
              :patch-mode "inner"}))
    (do
      (send! :html (str (:total model))
             {:selector "#connections-people-count"
              :patch-mode "inner"})
      (send! :html (presentation/people-results model)
             {:selector "#connections-people-results"
              :patch-mode "outer"})
      (when-let [switch (presentation/common-connections-switch model)]
        (send! :html switch
               {:selector "#common-connections-switch"
                :patch-mode "outer"}))))
  (send! :signals {:connectionsOffset (:next-offset model)
                   :connectionsExhausted (:exhausted? model)}))

(defn- refresh-people!
  [send! deps req owner-id viewer-id]
  (when (:list-people-use-case deps)
    (when-let [model (people-model deps req {:owner-id owner-id
                                             :viewer-id viewer-id
                                             :query (people-query req)
                                             :offset 0
                                             :common-only? (people-common-only? req)})]
      (send-people-patch! send! model "inner"))))

(defn- send-banner!
  [send! model]
  (when-let [action (presentation/connection-action model)]
    (send! :html action
           {:selector "#profile-connection-action"
            :patch-mode "outer"})))

(defn- connect-note
  [req]
  (or (request-signal req :connectNote :connect-note :note)
      (get-in req [:form-params "note"])
      (get-in req [:params :note])
      (get-in req [:params "note"])))

(defn- action-success
  [deps req {:keys [viewer-id owner-id connection state close-modal?]}]
  (if (d*/datastar-request? req)
    (with-sse req
      (fn [send!]
        (when close-modal?
          (send! :signals {:connectModalOpen false
                           :connectNoteError ""}))
        (send-banner! send! (banner-model deps req viewer-id owner-id connection))
        (when (= :connected state)
          (refresh-people! send! deps req owner-id viewer-id))))
    {:status 303
     :headers {"Location" (profile-url deps owner-id)}}))

(defn connect-profile
  [deps req]
  (let [{:keys [viewer-id owner-id error]} (action-ids req)]
    (if error
      (failure deps req error)
      (if (owner-missing? deps owner-id)
        (failure deps req :not-found)
        (let [[status result errors] ((:request-connection-use-case deps)
                                      {:requester-id viewer-id
                                       :addressee-id owner-id
                                       :note (connect-note req)})]
          (if (= :ok status)
            (action-success deps req (assoc result
                                            :viewer-id viewer-id
                                            :owner-id owner-id
                                            :close-modal? true))
            (connect-failure deps req (:error errors))))))))

(defn accept-profile-connection
  [deps req]
  (let [{:keys [viewer-id owner-id error]} (action-ids req)]
    (if error
      (failure deps req error)
      (if (owner-missing? deps owner-id)
        (failure deps req :not-found)
        (let [[status result errors] ((:accept-connection-use-case deps)
                                      {:viewer-id viewer-id
                                       :requester-id owner-id})]
          (if (= :ok status)
            (action-success deps req (assoc result :viewer-id viewer-id :owner-id owner-id))
            (failure deps req (:error errors))))))))

(defn- requests-offset
  [req]
  (or (->long (request-signal req :connectionRequestsOffset
                              :connection-requests-offset :offset))
      (->long (get-in req [:query-params "offset"]))
      0))

(defn- incoming-requests-model
  [deps req addressee-id offset force-visible?]
  (when-let [use-case (:incoming-requests-use-case deps)]
    (let [[status result] (use-case {:addressee-id addressee-id
                                     :offset offset
                                     :limit requests-limit})]
      (when (= :ok status)
        (view-models/connection-requests-view-model
         {:addressee-id addressee-id
          :result result
          :asset-url (:asset-url deps)
          :link-for-route (:link-for-route deps)
          :translator (:translator deps)
          :locale (:locale req)
          :force-visible? force-visible?})))))

(defn- send-requests-patch!
  [send! model patch-mode]
  (if (= "append" patch-mode)
    (do
      (send! :html (map requests-presentation/request-row (:requests model))
             {:selector "#connection-requests-list" :patch-mode "append"})
      (send! :html (:summary model)
             {:selector "#connection-requests-summary" :patch-mode "inner"})
      (send! :signals {:connectionRequestsOffset (:next-offset model)
                       :connectionRequestsExhausted (:exhausted? model)}))
    (when model
      (send! :html (requests-presentation/section model)
             {:selector "#connection-requests-section" :patch-mode "outer"})
      (send! :signals {:connectionRequestsOffset (:next-offset model)
                       :connectionRequestsExhausted (:exhausted? model)}))))

(defn show-connection-requests
  "The own-Profile Connection requests queue. Datastar append requests add the
  next page; other requests return the card fragment."
  [deps req]
  (let [viewer-id (get-in req [:session :user-id])]
    (if (nil? viewer-id)
      (failure deps req :unauthenticated)
      (let [mode (patch-mode req)
            offset (if (= "append" mode) (requests-offset req) 0)
            model (incoming-requests-model deps req viewer-id offset true)]
        (if (d*/datastar-request? req)
          (with-sse req
            (fn [send!]
              (send-requests-patch! send! model mode)))
          {:status 200
           :headers {"content-type" "text/html; charset=utf-8"}
           :body (or (requests-presentation/section model)
                     [:div {:id "connection-requests-section"}])})))))

(defn- requests-total
  [deps addressee-id]
  (when-let [use-case (:incoming-requests-use-case deps)]
    (let [[status result] (use-case {:addressee-id addressee-id
                                     :offset 0
                                     :limit 1})]
      (when (= :ok status)
        (:total result)))))

(defn- loaded-requests-offset
  [req]
  (max 0 (dec (or (->long (request-signal req :connectionRequestsOffset
                                           :connection-requests-offset :offset))
                  0))))

(defn- requests-summary
  [deps req shown total exhausted?]
  (let [t (translation/translator-fn (:translator deps) (:locale req))]
    (cond
      (zero? total) (t :connections/showing-all 0)
      exhausted? (t :connections/showing-all total)
      :else (t :connections/showing-of shown total))))

(defn- resolve-request!
  "Updates the queue in place after one request was accepted or declined. The
  acted-on row, badge and paging signals change without re-rendering the loaded
  pages; an emptied queue falls back to the section's empty state."
  [send! deps req viewer-id requester-id]
  (let [total (or (requests-total deps viewer-id) 0)]
    (if (zero? total)
      (when-let [model (incoming-requests-model deps req viewer-id 0 true)]
        (send! :html (requests-presentation/section model)
               {:selector "#connection-requests-section" :patch-mode "outer"})
        (send! :signals {:connectionRequestsOffset (:next-offset model)
                         :connectionRequestsExhausted (:exhausted? model)}))
      (let [offset (min total (loaded-requests-offset req))
            exhausted? (>= offset total)]
        (send! :html "" {:selector (str "#connection-request-" requester-id)
                         :patch-mode "remove"})
        (send! :html (str total)
               {:selector "#connection-requests-count" :patch-mode "inner"})
        (send! :html (requests-summary deps req offset total exhausted?)
               {:selector "#connection-requests-summary" :patch-mode "inner"})
        (send! :signals {:connectionRequestsOffset offset
                         :connectionRequestsExhausted exhausted?})
        (when exhausted?
          (send! :html "" {:selector "#connection-requests-load-more"
                           :patch-mode "remove"}))))))

(defn- request-action
  [deps req use-case-key refresh-people?]
  (let [viewer-id (get-in req [:session :user-id])
        requester-id (parse-uuid (str (get-in req [:path-params :requester-id])))]
    (cond
      (nil? viewer-id)
      (failure deps req :unauthenticated)

      (nil? requester-id)
      (failure deps req :bad-request)

      :else
      (let [[status _result errors] ((get deps use-case-key)
                                     {:viewer-id viewer-id
                                      :requester-id requester-id})]
        (if (= :ok status)
          (if (d*/datastar-request? req)
            (with-sse req
              (fn [send!]
                (resolve-request! send! deps req viewer-id requester-id)
                (when refresh-people?
                  (refresh-people! send! deps req viewer-id viewer-id))))
            {:status 303
             :headers {"Location" (my-profile-url deps)}})
          (failure deps req (:error errors)))))))

(defn accept-connection-request
  [deps req]
  (request-action deps req :accept-connection-use-case true))

(defn decline-connection-request
  [deps req]
  (request-action deps req :deny-connection-use-case false))

(defn- bulk-success
  [deps req viewer-id refresh-people?]
  (if (d*/datastar-request? req)
    (with-sse req
      (fn [send!]
        (when-let [model (incoming-requests-model deps req viewer-id 0 true)]
          (send! :html (requests-presentation/section model)
                 {:selector "#connection-requests-section"
                  :patch-mode "outer"}))
        (when refresh-people?
          (refresh-people! send! deps req viewer-id viewer-id))))
    {:status 303
     :headers {"Location" (my-profile-url deps)}}))

(defn accept-all-connection-requests
  [deps req]
  (let [viewer-id (get-in req [:session :user-id])]
    (if (nil? viewer-id)
      (failure deps req :unauthenticated)
      (let [[status _errors] ((:accept-all-connections-use-case deps)
                              {:addressee-id viewer-id})]
        (if (= :ok status)
          (bulk-success deps req viewer-id true)
          (failure deps req :connection-failed))))))

(defn deny-all-connection-requests
  [deps req]
  (let [viewer-id (get-in req [:session :user-id])]
    (if (nil? viewer-id)
      (failure deps req :unauthenticated)
      (let [[status _errors] ((:deny-all-connections-use-case deps)
                              {:addressee-id viewer-id})]
        (if (= :ok status)
          (bulk-success deps req viewer-id false)
          (failure deps req :connection-failed))))))

(defn- people-owner
  [req]
  (let [raw (get-in req [:path-params :id])]
    (cond
      (or (nil? raw) (= "me" (str raw)))
      (if-let [user-id (get-in req [:session :user-id])]
        {:owner-id user-id}
        {:error :unauthenticated})

      (uuid? raw) {:owner-id raw}
      (parse-uuid (str raw)) {:owner-id (parse-uuid (str raw))}
      :else {:error :bad-request})))

(defn show-profile-people
  [deps req]
  (let [{:keys [owner-id error]} (people-owner req)]
    (cond
      error
      (failure deps req error)

      (owner-missing? deps owner-id)
      (failure deps req :not-found)

      :else
      (let [viewer-id (get-in req [:session :user-id])
            model (people-model deps req {:owner-id owner-id
                                          :viewer-id viewer-id
                                          :query (people-query req)
                                          :offset (if (= "append" (patch-mode req))
                                                    (people-offset req)
                                                    0)
                                          :common-only? (people-common-only? req)})]
        (if (d*/datastar-request? req)
          (with-sse req
            (fn [send!]
              (send-people-patch! send! model (patch-mode req))))
          {:status 200
           :headers {"content-type" "text/html; charset=utf-8"}
           :body (presentation/people-fragment model)})))))


