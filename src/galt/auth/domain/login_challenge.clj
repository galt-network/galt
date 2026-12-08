(ns galt.auth.domain.login-challenge)

(def lifetime-seconds
  "How long a Challenge stays scannable."
  60)

(def completion-window-ms
  "How long a verified login may be completed by the browser session that requested it."
  (* 10 60 1000))

(defrecord LoginChallenge [id method purpose challenge user-id session-key
                           expires-at used-at created-user completed-at])

(defn now-ms
  []
  (System/currentTimeMillis))
