(ns galt.auth.adapters.view-models
  (:require [galt.auth.domain.identity :as id])
  (:import [java.time Instant ZoneId]
           [java.time.format DateTimeFormatter]))

(def ^:private last-used-format
  (DateTimeFormatter/ofPattern "d MMM yyyy, HH:mm"))

(defn- last-used
  [used-at]
  (-> (Instant/ofEpochMilli used-at) (.atZone (ZoneId/systemDefault)) (.format last-used-format)))

(defn- identity-model
  [method identity]
  (cond-> {:link-url (str "/login/" (name method) "/link")
           :unlink-url (str "/users/me/identities/" (name method) "/unlink")}
    identity (assoc :linked? true
                    :key-label (id/key-label (:pub-key identity))
                    :last-used (last-used (:last-used-at identity)))))

(defn linked-identities
  "Model of the Linked Identities page: the Identities of a User by method, plus the error of a refused Unlink."
  [identities error]
  {:error error
   :lightning (identity-model :lightning (:lightning identities))
   :nostr (identity-model :nostr (:nostr identities))})

(defn login-success
  [{:keys [method pub-key]} {:keys [continue-url profile-url]}]
  {:method-label (if (= :lightning method) "Lightning" "Nostr")
   :key-label (id/key-label pub-key)
   :continue-url continue-url
   :profile-url profile-url
   :redirect-ms 10000})
