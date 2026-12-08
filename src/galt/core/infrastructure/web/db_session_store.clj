(ns galt.core.infrastructure.web.db-session-store
  (:require
   [clojure.edn :as edn]
   [clojure.string :as str]
   [galt.core.adapters.db-access :refer [query-one]]
   [galt.core.adapters.db-result-transformations :refer [plain-row]]
   [ring.middleware.session.store :refer [SessionStore]]))

(def max-age-seconds (* 30 24 60 60))

(defn- expires-at []
  [:raw (str "now() + interval '" max-age-seconds " seconds'")])

(defrecord DbSessionStore [db-access]
  SessionStore

  (read-session [_ session-key]
    (->> {:update :sessions
          :set {:expires-at (expires-at)}
          :where [:and [:= :id session-key] [:> :expires-at [:raw "now()"]]]
          :returning [:data]}
         (query-one db-access ,,,)
         plain-row
         :data
         some->>
         edn/read-string))

  (write-session [_ session-key data]
    (when (zero? (rand-int 100))
      (query-one db-access {:delete-from :sessions :where [:< :expires-at [:raw "now()"]]}))
    (let [session-key (or session-key (str (random-uuid)))]
      (query-one db-access {:insert-into [:sessions]
                            :values [{:id session-key :data (pr-str data) :expires-at (expires-at)}]
                            :on-conflict [:id]
                            :do-update-set {:data :excluded.data :expires-at :excluded.expires-at}
                            :returning [:id]})
      session-key))

  (delete-session [_ session-key]
    (query-one db-access {:delete-from :sessions :where [:= :id session-key]})
    nil))

(defn new-db-session-store
  [db-access]
  (->DbSessionStore db-access))

(defn cookie-attrs
  "Attributes of the session cookie. `Secure` once the site is served over https."
  [root-url]
  (cond-> {:http-only true :same-site :lax :max-age max-age-seconds}
    (str/starts-with? (str root-url) "https") (assoc :secure true)))
