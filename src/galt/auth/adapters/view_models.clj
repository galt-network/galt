(ns galt.auth.adapters.view-models
  (:require [galt.auth.domain.identity :as id]
            [galt.shared.translation :as translation])
  (:import [java.time Instant ZoneId]
           [java.time.format DateTimeFormatter]
           [java.util Date]))

(def ^:private last-used-format
  (DateTimeFormatter/ofPattern "d MMM yyyy, HH:mm"))

(defn- last-used
  [used-at translator locale]
  (if translator
    (translation/format-date-time translator locale (Date/from (Instant/ofEpochMilli used-at)))
    (-> (Instant/ofEpochMilli used-at) (.atZone (ZoneId/systemDefault)) (.format last-used-format))))

(defn- identity-model
  [method identity translator locale]
  (cond-> {:link-url (str "/login/" (name method) "/link")
           :unlink-url (str "/users/me/identities/" (name method) "/unlink")}
    identity (assoc :linked? true
                    :key-label (id/key-label (:pub-key identity))
                    :last-used (last-used (:last-used-at identity) translator locale))))

(defn linked-identities
  "Model of the Linked Identities page: the Identities of a User by method, plus the error of a refused Unlink."
  ([identities error]
   (linked-identities identities error nil nil))
  ([identities error translator locale]
   {:error error
    :translator translator
    :locale locale
    :lightning (identity-model :lightning (:lightning identities) translator locale)
    :nostr (identity-model :nostr (:nostr identities) translator locale)}))

(defn login-success
  ([challenge opts]
   (login-success challenge opts nil nil))
  ([{:keys [method pub-key]} {:keys [continue-url profile-url]} translator locale]
   {:method-label (if (= :lightning method) "Lightning" "Nostr")
    :key-label (id/key-label pub-key)
    :continue-url continue-url
    :profile-url profile-url
    :redirect-ms 10000
    :translator translator
    :locale locale}))
