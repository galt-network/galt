(ns galt.core.infrastructure.web.live-connections
  "In-memory registry of the open live (SSE) connections, indexed by User id.

  The registry is a value with its own state so a test or another server can
  own one without sharing a global atom. Anonymous connections are kept (they
  receive heartbeats) but only a signed-in User's connections make that User
  Online."
  (:import
   [java.util UUID]
   [java.util.concurrent Executors ScheduledExecutorService ThreadFactory
    TimeUnit]))

(def heartbeat-event
  "The SSE event sent on an otherwise idle connection so proxies keep it open."
  {:type "heartbeat" :data ["1"]})

(defprotocol LiveConnections
  (connect!
    [registry connection]
    "Adds `connection` ({:user-id, :send! (fn [event])}) and returns its id.")
  (disconnect!
    [registry connection-id]
    "Forgets the connection. Safe to call more than once.")
  (online?
    [registry user-id]
    "True when the User has at least one open live connection.")
  (online-connected-at
    [registry]
    "Returns a map of {user-id latest-connected-at-ms} for all signed-in online Users.")
  (send-to-user!
    [registry user-id event]
    "Writes `event` to every open connection of one signed-in User.")
  (broadcast!
    [registry event]
    "Writes `event` to every open connection of every signed-in User.")
  (stop!
    [registry]
    "Stops the registry's background work and forgets every connection."))

(defn- remove-connection
  [state connection-id]
  (let [user-id (get-in state [:by-id connection-id :user-id])]
    (-> state
        (update :by-id dissoc connection-id)
        (update :by-user
                (fn [by-user]
                  (let [ids (disj (get by-user user-id #{}) connection-id)]
                    (if (seq ids)
                      (assoc by-user user-id ids)
                      (dissoc by-user user-id))))))))

(defn- send-to-connection!
  "Writes one event to one connection. A failed write drops the connection."
  [registry connection-id event]
  (when-let [send! (get-in @(:state registry) [:by-id connection-id :send!])]
    (try
      (send! event)
      (catch Throwable _
        (disconnect! registry connection-id)))))

(defn- schedule-heartbeat!
  [registry connection-id]
  (let [interval (long (:heartbeat-ms registry))
        task (.scheduleAtFixedRate ^ScheduledExecutorService (:scheduler registry)
                                   ^Runnable #(send-to-connection! registry connection-id heartbeat-event)
                                   interval interval TimeUnit/MILLISECONDS)]
    (swap! (:state registry)
           (fn [state]
             (if (get-in state [:by-id connection-id])
               (assoc-in state [:by-id connection-id :heartbeat] task)
               (do (.cancel ^java.util.concurrent.Future task false)
                   state))))))

(defrecord LiveConnectionRegistry [state heartbeat-ms scheduler]
  LiveConnections
  (connect! [this connection]
    (let [id (str (UUID/randomUUID))
          connection (assoc connection
                            :id id
                            :connected-at (System/currentTimeMillis))]
      (swap! state
             (fn [{:keys [by-id by-user] :as current}]
               (assoc current
                      :by-id (assoc by-id id connection)
                      :by-user (update by-user (:user-id connection) (fnil conj #{}) id))))
      (when (pos? (long heartbeat-ms))
        (schedule-heartbeat! this id))
      id))
  (disconnect! [_ connection-id]
    (let [heartbeat (get-in @state [:by-id connection-id :heartbeat])]
      (swap! state remove-connection connection-id)
      (when heartbeat (.cancel ^java.util.concurrent.Future heartbeat false))
      nil))
  (online? [_ user-id]
    (and (some? user-id)
         (boolean (seq (get-in @state [:by-user user-id])))))
  (online-connected-at [_]
    (let [{:keys [by-id by-user]} @state]
      (reduce-kv (fn [acc user-id conn-ids]
                   (if (and (some? user-id) (seq conn-ids))
                     (assoc acc user-id (transduce (keep #(get-in by-id [% :connected-at]))
                                                   max 0 conn-ids))
                     acc))
                 {}
                 by-user)))
  (send-to-user! [this user-id event]
    (when (some? user-id)
      (doseq [connection-id (get-in @state [:by-user user-id])]
        (send-to-connection! this connection-id event)))
    nil)
  (broadcast! [this event]
    (doseq [user-id (remove nil? (keys (:by-user @state)))
            connection-id (get-in @state [:by-user user-id])]
      (send-to-connection! this connection-id event))
    nil)
  (stop! [_]
    (doseq [heartbeat (keep :heartbeat (vals (:by-id @state)))]
      (.cancel ^java.util.concurrent.Future heartbeat false))
    (.shutdownNow ^ScheduledExecutorService scheduler)
    (reset! state {:by-id {} :by-user {}})
    nil))

(defn- daemon-thread-factory
  []
  (reify ThreadFactory
    (newThread [_ runnable]
      (doto (Thread. ^Runnable runnable)
        (.setDaemon true)
        (.setName "galt-live-heartbeat")))))

(defn new-registry
  [{:keys [heartbeat-ms] :or {heartbeat-ms 25000}}]
  (->LiveConnectionRegistry (atom {:by-id {} :by-user {}})
                            heartbeat-ms
                            (Executors/newSingleThreadScheduledExecutor (daemon-thread-factory))))
