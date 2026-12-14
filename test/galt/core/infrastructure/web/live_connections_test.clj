(ns galt.core.infrastructure.web.live-connections-test
  "The live connection registry over a real local http-kit server."
  (:require
   [clojure.string :as str]
   [clojure.test :refer [deftest is]]
   [galt.core.infrastructure.web.live-connections :as live]
   [galt.core.infrastructure.web.routes :as sut]
   [org.httpkit.server :as hk]
   [ring.middleware.session.memory :as memory]
   [ring.middleware.session.store :as ss])
  (:import
   [java.io BufferedReader InputStreamReader]
   [java.net Socket]
   [java.util UUID]))

(defn- start-app
  [registry]
  (let [store (memory/memory-store)
        handler (sut/handler store
                             (sut/router {:live-connections registry
                                          :with-layout (fn [_deps handler] handler)
                                          :with-new-layout (fn [_deps handler] handler)})
                             {:find-user-by-id (constantly nil)})
        server (hk/run-server handler {:port 0 :legacy-return-value? false})]
    {:port (hk/server-port server)
     :store store
     :stop (fn []
             (deref (hk/server-stop! server) 5000 nil)
             (live/stop! registry))}))

(defn- signed-in
  [app user-id]
  (let [session-id (str (UUID/randomUUID))]
    (ss/write-session (:store app) session-id {:user-id user-id})
    session-id))

(defn- open-stream
  [app session-id]
  (let [socket (Socket. "localhost" (int (:port app)))]
    (.setSoTimeout socket 5000)
    (let [out (.getOutputStream socket)
          in (BufferedReader. (InputStreamReader. (.getInputStream socket) "UTF-8"))
          request (str "GET /live-sse HTTP/1.1\r\n"
                       "Host: localhost:" (:port app) "\r\n"
                       "Accept: text/event-stream\r\n"
                       (when session-id
                         (str "Cookie: ring-session=" session-id "\r\n"))
                       "\r\n")]
      (.write out (.getBytes request "UTF-8"))
      (.flush out)
      (let [status (.readLine in)
            headers (loop [headers {}]
                      (let [line (.readLine in)]
                        (if (or (nil? line) (empty? line))
                          headers
                          (let [[name value] (str/split line #": " 2)]
                            (recur (assoc headers (str/lower-case name) value))))))
            lines (atom [])]
        (future
          (try
            (loop []
              (when-let [line (.readLine in)]
                (swap! lines conj line)
                (recur)))
            (catch Exception _ nil)))
        {:socket socket
         :status status
         :headers headers
         :lines lines}))))

(defn- close-stream
  [{:keys [socket]}]
  (.close socket))

(defn- body-text
  [{:keys [lines]}]
  (str/join "\n" @lines))

(defn- wait-for
  [pred timeout-ms]
  (let [deadline (+ (System/currentTimeMillis) timeout-ms)]
    (loop []
      (or (pred)
          (when (< (System/currentTimeMillis) deadline)
            (Thread/sleep 20)
            (recur))))))

(defn- wait-for-line
  [stream text timeout-ms]
  (wait-for #(str/includes? (body-text stream) text) timeout-ms))

(deftest signed-in-stream-makes-the-user-online
  (let [registry (live/new-registry {:heartbeat-ms 60000})
        app (start-app registry)
        user-id (UUID/randomUUID)]
    (try
      (let [stream (open-stream app (signed-in app user-id))]
        (is (str/starts-with? (:status stream) "HTTP/1.1 200"))
        (is (str/includes? (get-in stream [:headers "content-type"]) "text/event-stream"))
        (is (wait-for #(live/online? registry user-id) 3000))
        (close-stream stream)
        (is (wait-for #(not (live/online? registry user-id)) 3000)))
      (finally ((:stop app))))))

(deftest heartbeat-arrives-on-an-idle-stream
  (let [registry (live/new-registry {:heartbeat-ms 100})
        app (start-app registry)
        user-id (UUID/randomUUID)]
    (try
      (let [stream (open-stream app (signed-in app user-id))]
        (is (wait-for-line stream "event: heartbeat" 3000))
        (is (wait-for-line stream "data: 1" 3000))
        (close-stream stream))
      (finally ((:stop app))))))

(deftest anonymous-streams-are-kept-but-never-online
  (let [registry (live/new-registry {:heartbeat-ms 100})
        app (start-app registry)]
    (try
      (let [stream (open-stream app nil)]
        ;; the heartbeat proves the anonymous connection is registered and kept
        (is (wait-for-line stream "event: heartbeat" 3000))
        (is (not (live/online? registry nil)))
        (is (not (live/online? registry (UUID/randomUUID))))
        (close-stream stream))
      (finally ((:stop app))))))

(deftest message-to-one-user-reaches-only-that-users-streams
  (let [registry (live/new-registry {:heartbeat-ms 100})
        app (start-app registry)
        alice-id (UUID/randomUUID)
        bob-id (UUID/randomUUID)]
    (try
      (let [alice-1 (open-stream app (signed-in app alice-id))
            alice-2 (open-stream app (signed-in app alice-id))
            bob (open-stream app (signed-in app bob-id))
            anonymous (open-stream app nil)]
        (doseq [stream [alice-1 alice-2 bob anonymous]]
          (is (wait-for-line stream "event: heartbeat" 3000)))
        (live/send-to-user! registry alice-id {:type "message" :data ["for-alice"]})
        (is (wait-for-line alice-1 "data: for-alice" 3000))
        (is (wait-for-line alice-2 "data: for-alice" 3000))
        (Thread/sleep 300)
        (is (not (str/includes? (body-text bob) "for-alice")))
        (is (not (str/includes? (body-text anonymous) "for-alice")))
        (doseq [stream [alice-1 alice-2 bob anonymous]]
          (close-stream stream)))
      (finally ((:stop app))))))

(deftest broadcast-reaches-every-signed-in-stream-and-no-anonymous-one
  (let [registry (live/new-registry {:heartbeat-ms 100})
        app (start-app registry)
        alice-id (UUID/randomUUID)
        bob-id (UUID/randomUUID)]
    (try
      (let [alice (open-stream app (signed-in app alice-id))
            bob (open-stream app (signed-in app bob-id))
            anonymous (open-stream app nil)]
        (doseq [stream [alice bob anonymous]]
          (is (wait-for-line stream "event: heartbeat" 3000)))
        (live/broadcast! registry {:type "message" :data ["for-everyone"]})
        (is (wait-for-line alice "data: for-everyone" 3000))
        (is (wait-for-line bob "data: for-everyone" 3000))
        (Thread/sleep 300)
        (is (not (str/includes? (body-text anonymous) "for-everyone")))
        (doseq [stream [alice bob anonymous]]
          (close-stream stream)))
      (finally ((:stop app))))))

(deftest failed-write-drops-the-connection
  (let [registry (live/new-registry {:heartbeat-ms 60000})
        user-id (UUID/randomUUID)]
    (try
      (live/connect! registry
                     {:user-id user-id
                      :send! (fn [_] (throw (java.io.IOException. "broken pipe")))})
      (is (live/online? registry user-id))
      (live/send-to-user! registry user-id {:type "message" :data ["hello"]})
      (is (not (live/online? registry user-id)))
      (finally (live/stop! registry)))))

(deftest failed-heartbeat-write-drops-the-connection
  (let [registry (live/new-registry {:heartbeat-ms 50})
        user-id (UUID/randomUUID)]
    (try
      (live/connect! registry
                     {:user-id user-id
                      :send! (fn [_] (throw (java.io.IOException. "broken pipe")))})
      (is (live/online? registry user-id))
      (is (wait-for #(not (live/online? registry user-id)) 3000))
      (finally (live/stop! registry)))))

(deftest online-connected-at-tracks-latest-connection-per-user
  (let [registry (live/new-registry {:heartbeat-ms 60000})
        alice-id (UUID/randomUUID)
        bob-id (UUID/randomUUID)]
    (try
      (is (= {} (live/online-connected-at registry)))
      (let [c1 (live/connect! registry {:user-id alice-id :send! (fn [_])})
            _ (Thread/sleep 5)
            c2 (live/connect! registry {:user-id alice-id :send! (fn [_])})
            _ (live/connect! registry {:user-id nil :send! (fn [_])})
            _ (Thread/sleep 5)
            b1 (live/connect! registry {:user-id bob-id :send! (fn [_])})
            connected (live/online-connected-at registry)]
        (is (= #{alice-id bob-id} (set (keys connected))))
        (is (number? (get connected alice-id)))
        (is (number? (get connected bob-id)))
        (is (<= (get connected alice-id) (get connected bob-id)))
        (live/disconnect! registry c2)
        (is (contains? (live/online-connected-at registry) alice-id))
        (live/disconnect! registry c1)
        (is (not (contains? (live/online-connected-at registry) alice-id)))
        (live/disconnect! registry b1)
        (is (= {} (live/online-connected-at registry))))
      (finally (live/stop! registry)))))
