(ns galt.auth.domain.use-cases.issue-challenge
  (:require [galt.auth.domain.login-challenge :as lc]
            [galt.auth.domain.login-challenge-repository :as challenges]))

(defn issue-challenge-use-case
  "Stores a fresh Challenge bound to the browser session that will wait for it."
  [{:keys [challenges generate-challenge gen-id now] :or {now lc/now-ms}}
   {:keys [method purpose user-id session-key]}]
  (let [now-ms (now)
        record (lc/map->LoginChallenge
                {:id (gen-id)
                 :method method
                 :purpose purpose
                 :challenge (generate-challenge)
                 :user-id user-id
                 :session-key session-key
                 :expires-at (+ now-ms (* lc/lifetime-seconds 1000))})]
    (challenges/add-challenge! challenges record)
    [:ok record]))
