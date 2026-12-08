(ns galt.auth.adapters.rate-limit)

(defn- keep-fresh
  [now window-ms hits]
  (if (< (count hits) 10000)
    hits
    (into {} (remove (fn [[_ [start _]]] (> (- now start) window-ms)) hits))))

(defn wrap-rate-limit
  "Answers 429 once a client IP made more than `limit` requests inside `window-ms`."
  ;; shortcut: counts per JVM and trusts the client address the server derives from X-Forwarded-For,
  ;; use a shared store behind several instances or untrusted proxies
  [handler {:keys [limit window-ms] :or {window-ms 60000}}]
  (let [hits (atom {})]
    (fn [req]
      (let [now (System/currentTimeMillis)
            ip (:remote-addr req)
            hits-in-window (-> (swap! hits
                                      (fn [hits]
                                        (let [hits (keep-fresh now window-ms hits)
                                              [start n] (get hits ip [now 0])]
                                          (assoc hits ip [(if (> (- now start) window-ms) now start) (inc n)]))))
                                (get ip)
                                second)]
        (if (> hits-in-window limit)
          {:status 429 :headers {"Content-Type" "text/plain"} :body "Too many requests, try again in a minute."}
          (handler req))))))
