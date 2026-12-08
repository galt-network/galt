(ns galt.auth.domain.use-cases.linked-identities
  (:require [galt.auth.domain.identity :as id]
            [galt.auth.domain.identity-repository :as identities]))

(defn linked-identities-use-case
  "The Identities of a User by method."
  [{:keys [identities]} {:keys [user-id]}]
  [:ok (into {} (map (juxt :method identity))
            (identities/identities-by-user identities user-id))])

(defn unlink-identity-use-case
  [{:keys [identities]} {:keys [user-id method]}]
  (let [linked (map :method (identities/identities-by-user identities user-id))]
    (cond
      (not (contains? (set linked) method)) [:error "Identity is not linked"]
      (not (next linked)) [:error "Keep at least one identity linked"]
      :else (do (identities/remove-identity! identities user-id method)
                [:ok nil]))))
