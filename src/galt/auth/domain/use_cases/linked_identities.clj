(ns galt.auth.domain.use-cases.linked-identities
  (:require [galt.auth.domain.identity-repository :as identities]))

(defn linked-identities-use-case
  "The Identities of a User by method."
  [{:keys [identities]} {:keys [user-id]}]
  [:ok (into {} (map (juxt :method identity))
            (identities/identities-by-user identities user-id))])

(defn unlink-identity-use-case
  [{:keys [identities]} {:keys [user-id method]}]
  (let [linked (map :method (identities/identities-by-user identities user-id))]
    (cond
      (not (contains? (set linked) method)) [:error :auth/err-identity-not-linked]
      (not (next linked)) [:error :auth/err-keep-one-identity]
      :else (do (identities/remove-identity! identities user-id method)
                [:ok nil]))))
