(ns galt.auth.domain.use-cases.complete-login
  (:require [galt.auth.domain.identity-repository :as identities]
            [galt.auth.domain.login-challenge :as lc]
            [galt.auth.domain.login-challenge-repository :as challenges]))

(defn complete-login-use-case
  "Finishes the verified login that was waiting on this browser session. It can be completed once."
  [{:keys [challenges identities now] :or {now lc/now-ms}} {:keys [session-key]}]
  (if-let [{:keys [user-id method] :as record} (challenges/claim-challenge! challenges session-key (now))]
    [:ok (assoc record
                :pub-key (:pub-key (some #(when (= method (:method %)) %)
                                         (identities/identities-by-user identities user-id))))]
    [:error :auth/err-no-verified-login]))
