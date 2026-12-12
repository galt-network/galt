(ns galt.core.system
  (:require
   [clj-uuid]
   [clojure.edn]
   [clojure.java.io]
    [clojure.string :as str]
   [donut.system :as ds]
   [galt.core.adapters.db-access]
   [galt.core.adapters.db-asset-repository :refer [new-db-asset-repository]]
   [galt.core.adapters.link-generator :refer [link-for-route]]
   [galt.core.adapters.postgres-db-access :refer [new-db-access]]
   [galt.core.domain.use-cases.upload-asset :refer [upload-asset-use-case]]
   [galt.core.infrastructure.bitcoin.bouncy-castle-verify :refer [verify-signature]]
    [galt.auth.adapters.db-identity-repository :refer [new-db-identity-repository]]
    [galt.auth.adapters.db-login-challenge-repository :refer [new-db-login-challenge-repository]]
    [galt.auth.domain.login-challenge-repository :as lc-repo]
    [galt.auth.domain.use-cases.complete-login :refer [complete-login-use-case]]
    [galt.auth.domain.use-cases.issue-challenge :refer [issue-challenge-use-case]]
    [galt.auth.domain.use-cases.linked-identities :refer [linked-identities-use-case
                                                          unlink-identity-use-case]]
    [galt.auth.domain.use-cases.verify-login :refer [verify-lightning-login-use-case
                                                     verify-nostr-login-use-case]]
    [galt.auth.external.routes]
    [galt.core.infrastructure.bitcoin.lnurl :as lnurl]
   [galt.core.infrastructure.asset-stores :as asset-stores]
   [galt.core.infrastructure.database :as database]
   [galt.core.infrastructure.db-migrations :as db-migrations]
   [galt.core.infrastructure.name-generator :as name-generator]
   [galt.core.infrastructure.web.helpers :as web-helpers] ; TODO see if can be removed
   [galt.core.infrastructure.web.db-session-store :refer [new-db-session-store]]
   [galt.core.infrastructure.web.live-connections :as live-connections]
   [galt.core.infrastructure.web.routes :as core.routes]
   [galt.core.infrastructure.web.server :as web.server]
   [galt.groups.adapters.db-group-invitation-repository :refer [new-group-invitation-repository]]
   [galt.groups.adapters.db-group-join-request-repository :refer [new-group-join-request-repository]]
   [galt.groups.adapters.db-group-repository :refer [new-group-repository]]
   [galt.events.adapters.db-event-repository :refer [new-db-event-repository]]
   [galt.groups.adapters.handlers]
   [galt.groups.domain.group-invitation-repository :as gir]
   [galt.groups.domain.group-join-request-repository :as gjrr]
   [galt.groups.domain.group-repository :as gr]
   [galt.groups.domain.use-cases.add-group :refer [add-group-use-case]]
   [galt.groups.domain.use-cases.delete-group :refer [delete-group-use-case]]
   [galt.groups.domain.use-cases.edit-group :refer [edit-group-use-case]]
   [galt.groups.domain.use-cases.membership :refer [accept-invitation-use-case
                                                    approve-join-request-use-case
                                                    cancel-join-request-use-case
                                                    decline-invitation-use-case
                                                    decline-join-request-use-case
                                                    invite-user-use-case
                                                    leave-group-use-case
                                                    remove-member-use-case
                                                    request-to-join-use-case]]
   [galt.groups.domain.use-cases.new-group :refer [new-group-use-case]]
   [galt.groups.domain.use-cases.reestablish-group :refer [reestablish-group-use-case]]
   [galt.groups.domain.use-cases.update-group :refer [update-group-use-case]]
   [galt.groups.domain.use-cases.show-group :refer [show-group-use-case]]
   [galt.groups.domain.use-cases.list-groups :refer [list-groups-use-case]]
   [galt.groups.domain.use-cases.user-groups :refer [user-groups-use-case]]
   [galt.groups.external.routes]
   [galt.invitations.adapters.db-invitation-repository :refer [new-db-invitation-repository]]
   [galt.invitations.domain.invitation-repository :as ir]
   [galt.invitations.domain.use-cases.create-invitation :refer [create-invitation-use-case]]
   [galt.invitations.domain.use-cases.create-invitation-request :refer [create-invitation-request-use-case]]
   [galt.invitations.domain.use-cases.invitation-dashboard :refer [invitation-dashboard-use-case]]
   [galt.invitations.external.routes]
   [galt.posts.external.routes]
   [galt.locations.adapters.db-location-repository :refer [new-db-location-repository]]
   [galt.locations.domain.location-repository :as lr]
   [galt.locations.domain.resolve-location :as resolve-location]
   [galt.locations.external.routes]
   [galt.design.routes]
   [galt.world-map.adapters.placeables :as wp-placeables]
   [galt.world-map.domain.use-cases.publish-placeables :refer [publish-placeables-use-case]]
   [galt.world-map.domain.use-cases.send-globo-message :refer [send-globo-message-use-case]]
   [galt.world-map.external.routes]
   [galt.users.adapters.db-user-repository :refer [new-db-user-repository]]
   [galt.payments.adapters.db-payment-repository :refer [new-db-payment-repository]]
   [galt.payments.domain.payment-repository :as pr]
   [galt.users.domain.use-cases.search-users :refer [search-users-use-case]]
   [galt.users.domain.use-cases.show-profile :refer [show-profile-use-case]]
   [galt.users.domain.use-cases.complete-profile :refer [complete-profile-use-case]]
   [galt.users.domain.use-cases.update-user :refer [update-user-use-case]]
   [galt.posts.domain.use-cases.create-post :refer [create-post-use-case]]
   [galt.posts.domain.use-cases.update-post :refer [update-post-use-case]]
   [galt.posts.domain.use-cases.delete-post :refer [delete-post-use-case]]
   [galt.users.domain.user-repository :as ur]
   [galt.posts.domain.post-repository :as po-re]
   [galt.events.domain.event-repository :as er]
   [galt.posts.adapters.db-post-repository :refer [new-db-post-repository]]
   [galt.comments.adapters.db-comment-repository :refer [new-db-comment-repository]]
   [galt.connect.adapters.db-search-repository :refer [new-db-search-repository]]
   [galt.connect.adapters.db-map-points-repository :refer [new-db-map-points-repository]]
   [galt.connect.domain.use-cases.map-points :refer [map-points-use-case]]
   [galt.connections.adapters.db-connection-repository :refer [new-db-connection-repository]]
   [galt.connections.domain.use-cases.accept :refer [accept-connection-use-case]]
   [galt.connections.domain.use-cases.bulk :refer [accept-all-use-case deny-all-use-case]]
   [galt.connections.domain.use-cases.connect :refer [connect-use-case]]
   [galt.connections.domain.use-cases.deny :refer [deny-connection-use-case]]
   [galt.connections.domain.use-cases.people :refer [people-use-case]]
   [galt.connections.domain.use-cases.requests :refer [incoming-requests-use-case]]
   [galt.connections.domain.use-cases.show-connection :refer [show-connection-use-case]]
   [galt.connections.external.routes]
   [galt.learn.adapters.db-lesson-repository :refer [new-db-lesson-repository]]
   [galt.learn.adapters.db-learn-content-repository :refer [new-db-curriculum-repository
                                                             new-db-module-repository]]
   [galt.learn.adapters.db-topic-repository :refer [new-db-topic-repository]]
   [galt.learn.adapters.db-topic-suggestion-repository :refer [new-db-topic-suggestion-repository]]
   [galt.learn.domain.use-cases.recent-published-lessons :refer [recent-published-lessons-use-case]]
   [galt.users.external.routes]
   [galt.payments.adapters.btcpay-payment-gateway :refer [new-btcpay-payment-gateway]]
   [galt.payments.domain.payment-gateway :as pg]
   [galt.payments.domain.use-cases.membership-payment :refer [membership-payment-use-case]]
   [galt.payments.domain.use-cases.update-invoice :refer [update-invoice-use-case]]
   [galt.events.domain.use-cases.add-event :refer [add-event-use-case]]
   [galt.events.domain.use-cases.update-event :refer [update-event-use-case]]
   [galt.events.domain.use-cases.list-events :refer [list-events-use-case]]
   [galt.payments.external.routes]
   [galt.comments.external.routes]
   [galt.connect.external.routes]
   [galt.learn.external.routes]
   [galt.events.external.routes]
   [is.galt.globo.server :as globo-server]
   [reitit.ring]
   [taoensso.telemere :as tel])
  (:import
   [com.zaxxer.hikari HikariDataSource]))

(defn read-dotenv
  "Process env wins over this. shortcut: unquoted KEY=VALUE in cwd, no export prefix. Upgrade if values are quoted."
  [path]
  (reduce (fn [m line]
            (if-let [[_ k v] (re-matches #"([A-Za-z_][A-Za-z0-9_]*)=(.*)" line)]
              (assoc m k v)
              m))
          {}
          (try (str/split-lines (slurp path))
               (catch Exception _ []))))

(defn env-overrides
  "Process env wins, then .env, then EDN. Never invents a host port."
  [cfg]
  (let [file-env (read-dotenv ".env")
        lookup (fn [name] (or (System/getenv name) (get file-env name)))
        host-port (lookup "APP_HOST_PORT")
        root (or (lookup "GALT_ROOT_URL")
                 (when (seq host-port) (str "http://127.0.0.1:" host-port)))
        or-env (fn [env-name k] (or (lookup env-name) (get cfg k)))]
    (cond-> (assoc cfg
                   :btcpay-url (or-env "BTCPAY_URL" :btcpay-url)
                   :btcpay-api-key (or-env "BTCPAY_API_KEY" :btcpay-api-key)
                   :btcpay-store-id (or-env "BTCPAY_STORE_ID" :btcpay-store-id)
                   :btcpay-webhook-secret (or-env "BTCPAY_WEBHOOK_SECRET" :btcpay-webhook-secret)
                   :db-host (or-env "DB_HOST" :db-host)
                   :db-port (or (some-> (lookup "DB_PORT") parse-long) (get cfg :db-port))
                   :nostr-relays (or (:nostr-relays cfg) ["wss://relay.damus.io" "wss://nos.lol"]))
      (System/getenv "APP_PORT") (assoc :web-server-port (parse-long (System/getenv "APP_PORT")))
      (lookup "GALT_ASSET_STORE_BUCKET") (assoc-in [:asset-store :bucket] (lookup "GALT_ASSET_STORE_BUCKET"))
      (lookup "GALT_ASSET_STORE_ENDPOINT") (assoc-in [:asset-store :endpoint] (lookup "GALT_ASSET_STORE_ENDPOINT"))
      (lookup "GALT_ASSET_STORE_PUBLIC_BASE_URL") (assoc-in [:asset-store :public-base-url] (lookup "GALT_ASSET_STORE_PUBLIC_BASE_URL"))
      root (assoc :galt-root-url root)
      ;; Private asset URLs are built from the asset store's root URL.
      root (assoc-in [:asset-store :root-url] root))))

(defn config-path
  []
  (or (System/getenv "GALT_CONFIG")
      (case (System/getenv "GALT_ENV")
        "dev" "config/dev-galt.edn"
        "staging" "config/staging-galt.edn"
        "prod" "config/prod-galt.edn"
        nil)
      "config/default-config.edn"))

(defn get-config
  ([]
   (get-config (config-path)))
  ([config-path]
   (-> config-path
       clojure.java.io/file
       slurp
       clojure.edn/read-string
       env-overrides)))

(defn- upload-body-limit [upload-config]
  (apply max (vals upload-config)))

(defonce router-atom (atom nil))

(def system
  {::ds/defs
   {:env {}
    :storage
    {:db
     #::ds{:start
           (fn [{:keys [::ds/config]}] (database/create-pooled-datasource (database/make-config config)))
           :stop
           (fn [{::ds/keys [^HikariDataSource instance]}] (.close instance))
           :config
           {:user db-migrations/database-user
            :password db-migrations/database-pass
            :database db-migrations/database-name
            :host (ds/ref [:env :db-host])
            :port (ds/ref [:env :db-port])}}

     :db-access
     #::ds{:start
           (fn [{:keys [::ds/config]}] (new-db-access (config :db)))
           :config
           {:db (ds/ref [:storage :db])}}

     :group
     #::ds{:start
           (fn [{:keys [::ds/config]}] (new-group-repository (config :db-access)))

           :config
           {:db-access (ds/ref [:storage :db-access])}}

     :group-join-request
     #::ds{:start
           (fn [{:keys [::ds/config]}]
             (new-group-join-request-repository (config :db-access)))
           :config
           {:db-access (ds/ref [:storage :db-access])}}

     :group-invitation
     #::ds{:start
           (fn [{:keys [::ds/config]}]
             (new-group-invitation-repository (config :db-access)))
           :config
           {:db-access (ds/ref [:storage :db-access])}}

     :user
     #::ds{:start
           (fn [{:keys [::ds/config]}] (new-db-user-repository (config :db-access)))
           :config
           {:db-access (ds/ref [:storage :db-access])}}

     :connection
     #::ds{:start
           (fn [{:keys [::ds/config]}] (new-db-connection-repository (config :db-access)))
           :config
           {:db-access (ds/ref [:storage :db-access])}}

     :location
     #::ds{:start
           (fn [{:keys [::ds/config]}] (new-db-location-repository (config :db-access)))
           :config
           {:db-access (ds/ref [:storage :db-access])}}

     :invitation
     #::ds{:start
           (fn [{:keys [::ds/config]}] (new-db-invitation-repository (:db-access config)))
           :config
           {:db-access (ds/ref [:storage :db-access])}}

     :payment
     #::ds{:start
           (fn [{:keys [::ds/config]}] (new-db-payment-repository (:db-access config)))
           :config
           {:db-access (ds/ref [:storage :db-access])}}

     :post
     #::ds{:start
           (fn [{:keys [::ds/config]}] (new-db-post-repository (:db-access config)))
           :config
           {:db-access (ds/ref [:storage :db-access])}}

     :lesson
     #::ds{:start
           (fn [{:keys [::ds/config]}] (new-db-lesson-repository (:db-access config)))
           :config
           {:db-access (ds/ref [:storage :db-access])}}

     :module
     #::ds{:start
           (fn [{:keys [::ds/config]}] (new-db-module-repository (:db-access config)))
           :config
           {:db-access (ds/ref [:storage :db-access])}}

     :curriculum
     #::ds{:start
           (fn [{:keys [::ds/config]}] (new-db-curriculum-repository (:db-access config)))
           :config
           {:db-access (ds/ref [:storage :db-access])}}

     :topic
     #::ds{:start
           (fn [{:keys [::ds/config]}] (new-db-topic-repository (:db-access config)))
           :config
           {:db-access (ds/ref [:storage :db-access])}}

     :topic-suggestion
     #::ds{:start
           (fn [{:keys [::ds/config]}] (new-db-topic-suggestion-repository (:db-access config)))
           :config
           {:db-access (ds/ref [:storage :db-access])}}

     :event
     #::ds{:start
           (fn [{:keys [::ds/config]}] (new-db-event-repository (:db-access config)))
           :config
           {:db-access (ds/ref [:storage :db-access])}}

     :comment
     #::ds{:start
           (fn [{:keys [::ds/config]}] (new-db-comment-repository (:db-access config)))
           :config
           {:db-access (ds/ref [:storage :db-access])}}

     :search
     #::ds{:start
           (fn [{:keys [::ds/config]}] (new-db-search-repository (:db-access config)))
           :config
           {:db-access (ds/ref [:storage :db-access])}}

     :map-points
     #::ds{:start
           (fn [{:keys [::ds/config]}] (new-db-map-points-repository (:db-access config)))
           :config
           {:db-access (ds/ref [:storage :db-access])}}

     :asset
     #::ds{:start
           (fn [{:keys [::ds/config]}] (new-db-asset-repository (:db-access config)))
           :config
           {:db-access (ds/ref [:storage :db-access])}}

     :file-storage
     #::ds{:start
           (fn [{:keys [::ds/config]}]
             (asset-stores/new-file-storage config))
           :config
           {:asset-store (ds/ref [:env :asset-store])}}

      :session-store
      #::ds{:start
            (fn [{:keys [::ds/config]}] (new-db-session-store (:db-access config)))
            :config
            {:db-access (ds/ref [:storage :db-access])}}

      :live-connections
      #::ds{:start
            (fn [_] (live-connections/new-registry {:heartbeat-ms 25000}))
            :stop
            (fn [{:keys [::ds/instance]}]
              (live-connections/stop! instance))}

      :identity
      #::ds{:start
            (fn [{:keys [::ds/config]}] (new-db-identity-repository (:db-access config)))
            :config
            {:db-access (ds/ref [:storage :db-access])}}

      :login-challenge
      #::ds{:start
            (fn [{:keys [::ds/config]}] (new-db-login-challenge-repository (:db-access config)))
            :config
            {:db-access (ds/ref [:storage :db-access])}}

      :admin-keys
      #::ds{:start
            (fn [{:keys [::ds/config]}] (set (map str/lower-case (remove nil? (:learn-admin-pubkeys config)))))
            :config
            {:learn-admin-pubkeys (ds/ref [:env :learn-admin-pubkeys])}}

     :globo-sse
     #::ds{:start
           (fn [{{:keys [mount-path placeables]} ::ds/config}]
             (globo-server/create-globo
              {:mount-path mount-path
               :placeables placeables
               :log-fn (fn [& args]
                         (tel/log! {:level :warn
                                    :msg (str (first args))
                                    :data (second args)}))}))
           :config
           {:mount-path (ds/ref [:env :globo-mount-path])
            :placeables (ds/ref [:storage :globo-placeables])}}

     :globo-placeables
     #::ds{:start (fn [_] (wp-placeables/per-user-placeables))}}

    :gateways
    {:payment
     #::ds{:start
           (fn [{{:keys [url store-id api-key]} ::ds/config}]
             (new-btcpay-payment-gateway url store-id api-key))
           :config
           {:url (ds/ref [:env :btcpay-url]) :store-id (ds/ref [:env :btcpay-store-id]) :api-key (ds/ref [:env :btcpay-api-key])}}}

    :use-cases
    {:create-invitation-request-use-case
     #::ds{:start
           (fn [{{:keys [user-repo invitation-repo]} ::ds/config}]
             (partial
              create-invitation-request-use-case
              {:find-user-by-id (partial ur/find-user-by-id user-repo)
               :user-invitation-requests (partial ir/user-invitation-requests invitation-repo)
               :add-invitation-request (partial ir/add-invitation-request invitation-repo)}))
           :config
           {:user-repo (ds/ref [:storage :user])
            :invitation-repo (ds/ref [:storage :invitation])}}

     :invitation-dashboard-use-case
     #::ds{:start
           (fn [{{:keys [db group-repo]} ::ds/config}]
             (partial
              invitation-dashboard-use-case
              {:query (partial galt.core.adapters.postgres-db-access/query db)
               :find-groups-by-user (partial gr/find-groups-by-user group-repo)
               :pub-key->name name-generator/generate}))
           :config
           {:db (ds/ref [:storage :db])
            :group-repo (ds/ref [:storage :group])}}

     :create-invitation-use-case
     #::ds{:start
           (fn [{{:keys [invitation-repo]} ::ds/config}]
             (partial
              create-invitation-use-case
              {:add-invitation (partial ir/add-invitation invitation-repo)}))
           :config
           {:invitation-repo (ds/ref [:storage :invitation])}}

     :add-group-use-case
     #::ds{:start
           (fn [{{:keys [group-repo location-repo user-repo]} ::ds/config}]
             (partial add-group-use-case
                      {:find-group-by-id (partial gr/find-group-by-id group-repo)
                       :find-user-by-id (partial ur/find-user-by-id user-repo)
                       :list-groups (partial gr/list-groups group-repo)
                       :add-group (partial gr/add-group group-repo)
                       :add-location (partial lr/add-location location-repo)
                       :gen-uuid clj-uuid/v7}))
           :config
           {:group-repo (ds/ref [:storage :group])
            :user-repo (ds/ref [:storage :user])
            :location-repo (ds/ref [:storage :location])}}

     :new-group-use-case
     #::ds{:start
           (fn [{{:keys [user-repo]} ::ds/config}]
             (partial new-group-use-case
                      {:find-user-by-id (partial ur/find-user-by-id user-repo)}))
           :config
           {:user-repo (ds/ref [:storage :user])}}

     :show-profile-use-case
     #::ds{:start
           (fn [{{:keys [user-repo location-repo]} ::ds/config}]
             (partial show-profile-use-case
                      {:find-user-by-id (partial ur/find-user-by-id user-repo)
                       :find-location-by-id (partial lr/find-location-by-id location-repo)}))
           :config
           {:user-repo (ds/ref [:storage :user])
            :location-repo (ds/ref [:storage :location])}}

     :request-connection-use-case
     #::ds{:start
           (fn [{{:keys [connection-repo]} ::ds/config}]
             (partial connect-use-case
                      {:request-connection (partial galt.connections.domain.connection-repository/request-connection
                                                    connection-repo)}))
           :config
           {:connection-repo (ds/ref [:storage :connection])}}

     :accept-connection-use-case
     #::ds{:start
           (fn [{{:keys [connection-repo]} ::ds/config}]
             (partial accept-connection-use-case
                      {:accept-connection (partial galt.connections.domain.connection-repository/accept-connection
                                                   connection-repo)}))
           :config
           {:connection-repo (ds/ref [:storage :connection])}}

     :deny-connection-use-case
     #::ds{:start
           (fn [{{:keys [connection-repo]} ::ds/config}]
             (partial deny-connection-use-case
                      {:deny-connection (partial galt.connections.domain.connection-repository/deny-connection
                                                 connection-repo)}))
           :config
           {:connection-repo (ds/ref [:storage :connection])}}

     :accept-all-connections-use-case
     #::ds{:start
           (fn [{{:keys [connection-repo]} ::ds/config}]
             (partial accept-all-use-case
                      {:accept-all-incoming (partial galt.connections.domain.connection-repository/accept-all-incoming
                                                     connection-repo)}))
           :config
           {:connection-repo (ds/ref [:storage :connection])}}

     :deny-all-connections-use-case
     #::ds{:start
           (fn [{{:keys [connection-repo]} ::ds/config}]
             (partial deny-all-use-case
                      {:deny-all-incoming (partial galt.connections.domain.connection-repository/deny-all-incoming
                                                   connection-repo)}))
           :config
           {:connection-repo (ds/ref [:storage :connection])}}

     :list-people-use-case
     #::ds{:start
           (fn [{{:keys [connection-repo]} ::ds/config}]
             (partial people-use-case
                      {:list-people (partial galt.connections.domain.connection-repository/list-people
                                             connection-repo)
                       :count-people (partial galt.connections.domain.connection-repository/count-people
                                              connection-repo)}))
           :config
           {:connection-repo (ds/ref [:storage :connection])}}

     :incoming-requests-use-case
     #::ds{:start
           (fn [{{:keys [connection-repo]} ::ds/config}]
             (partial incoming-requests-use-case
                      {:list-incoming-requests
                       (partial galt.connections.domain.connection-repository/list-incoming-requests
                                connection-repo)
                       :count-incoming-requests
                       (partial galt.connections.domain.connection-repository/count-incoming-requests
                                connection-repo)}))
           :config
           {:connection-repo (ds/ref [:storage :connection])}}

     :list-user-groups-use-case
     #::ds{:start
           (fn [{{:keys [group-repo]} ::ds/config}]
             (partial user-groups-use-case
                      {:list-user-groups (partial gr/list-user-groups group-repo)
                       :count-user-groups (partial gr/count-user-groups group-repo)}))
           :config
           {:group-repo (ds/ref [:storage :group])}}

     :show-connection-use-case
     #::ds{:start
           (fn [{{:keys [connection-repo]} ::ds/config}]
             (partial show-connection-use-case
                      {:find-connection (partial galt.connections.domain.connection-repository/find-connection
                                                 connection-repo)}))
           :config
           {:connection-repo (ds/ref [:storage :connection])}}

     :search-users-use-case
     #::ds{:start
           (fn [{{:keys [user-repo group-repo location-repo]} ::ds/config}]
             (partial search-users-use-case
                      {:list-users (partial ur/list-users user-repo)
                       :locations-by-id (partial lr/locations-by-id location-repo)
                       :find-groups-by-user (partial gr/find-groups-by-user group-repo)}))
           :config
           {:user-repo (ds/ref [:storage :user])
            :location-repo (ds/ref [:storage :location])
            :group-repo (ds/ref [:storage :group])}}

      :issue-challenge-use-case
      #::ds{:start
            (fn [{{:keys [login-challenge]} ::ds/config}]
              (partial issue-challenge-use-case
                       {:challenges login-challenge
                        :generate-challenge lnurl/random-hex
                        :gen-id clj-uuid/v7}))
            :config
            {:login-challenge (ds/ref [:storage :login-challenge])}}

      :verify-lightning-login-use-case
      #::ds{:start
            (fn [{{:keys [login-challenge identity user-repo admin-keys]} ::ds/config}]
              (partial verify-lightning-login-use-case
                       {:challenges login-challenge
                        :identities identity
                        :users user-repo
                        :gen-id clj-uuid/v7
                        :generate-name name-generator/generate
                        :admin-keys admin-keys
                        :verify-signature verify-signature}))
            :config
            {:login-challenge (ds/ref [:storage :login-challenge])
             :identity (ds/ref [:storage :identity])
             :user-repo (ds/ref [:storage :user])
             :admin-keys (ds/ref [:storage :admin-keys])}}

      :verify-nostr-login-use-case
      #::ds{:start
            (fn [{{:keys [login-challenge identity user-repo admin-keys]} ::ds/config}]
              (partial verify-nostr-login-use-case
                       {:challenges login-challenge
                        :identities identity
                        :users user-repo
                        :gen-id clj-uuid/v7
                        :generate-name name-generator/generate
                        :admin-keys admin-keys}))
            :config
            {:login-challenge (ds/ref [:storage :login-challenge])
             :identity (ds/ref [:storage :identity])
             :user-repo (ds/ref [:storage :user])
             :admin-keys (ds/ref [:storage :admin-keys])}}

      :complete-login-use-case
      #::ds{:start
            (fn [{{:keys [login-challenge identity]} ::ds/config}]
              (partial complete-login-use-case {:challenges login-challenge :identities identity}))
            :config
            {:login-challenge (ds/ref [:storage :login-challenge])
             :identity (ds/ref [:storage :identity])}}

      :linked-identities-use-case
      #::ds{:start
            (fn [{{:keys [identity]} ::ds/config}]
              (partial linked-identities-use-case {:identities identity}))
            :config
            {:identity (ds/ref [:storage :identity])}}

      :unlink-identity-use-case
      #::ds{:start
            (fn [{{:keys [identity]} ::ds/config}]
              (partial unlink-identity-use-case {:identities identity}))
            :config
            {:identity (ds/ref [:storage :identity])}}

     :update-user-use-case
     #::ds{:start
           (fn [{{:keys [location-repo user-repo]} ::ds/config}]
             (partial update-user-use-case
                      {:add-location (partial lr/add-location location-repo)
                       :find-user-by-id (partial ur/find-user-by-id user-repo)
                       :update-location (partial lr/update-location location-repo)
                       :update-user (partial ur/update-user user-repo)
                       :resolve-location (partial resolve-location/resolve-location location-repo)
                       :handle-available? (partial ur/handle-available? user-repo)}))
           :config
           {:user-repo (ds/ref [:storage :user])
            :location-repo (ds/ref [:storage :location])}}

     :complete-profile-use-case
     #::ds{:start
           (fn [{{:keys [user-repo]} ::ds/config}]
             (partial complete-profile-use-case
                      {:update-user (partial ur/update-user user-repo)}))
           :config
           {:user-repo (ds/ref [:storage :user])}}

     :update-group-use-case
     #::ds{:start
           (fn [{{:keys [group-repo location-repo]} ::ds/config}]
             (partial update-group-use-case
                      {:find-group-by-id (partial gr/find-group-by-id group-repo)
                       :find-membership-by-user (partial gr/find-membership-by-user group-repo)
                       :update-group (partial gr/update-group group-repo)
                       :list-groups (partial gr/list-groups group-repo)
                       :add-location (partial lr/add-location location-repo)
                       :update-location (partial lr/update-location location-repo)}))
           :config
           {:group-repo (ds/ref [:storage :group])
            :location-repo (ds/ref [:storage :location])}}

     :show-group-use-case
     #::ds{:start
           (fn [{{:keys [location-repo group-repo group-join-request-repo
                         group-invitation-repo user-repo event-repo]} ::ds/config}]
             (partial show-group-use-case
                      {:find-group-by-id (partial gr/find-group-by-id group-repo)
                       :find-location-by-id (partial lr/find-location-by-id location-repo)
                       :find-country-by-code (partial lr/find-country-by-code location-repo)
                       :find-membership-by-user (partial gr/find-membership-by-user group-repo)
                       :list-members (partial gr/list-members group-repo)
                       :list-events (partial er/list-events event-repo)
                       :locations-by-id (partial lr/locations-by-id location-repo)
                       :find-join-request (partial gjrr/find-join-request group-join-request-repo)
                       :list-join-requests (partial gjrr/list-join-requests group-join-request-repo)
                       :find-invitation (partial gir/find-invitation group-invitation-repo)
                       :list-invitations (partial gir/list-invitations group-invitation-repo)
                       :search-users-for-invitation
                       (partial ur/search-users-for-invitation user-repo)}))
           :config
           {:group-repo (ds/ref [:storage :group])
            :group-join-request-repo (ds/ref [:storage :group-join-request])
            :group-invitation-repo (ds/ref [:storage :group-invitation])
            :user-repo (ds/ref [:storage :user])
            :event-repo (ds/ref [:storage :event])
            :location-repo (ds/ref [:storage :location])}}

     :request-join-use-case
     #::ds{:start
           (fn [{{:keys [group-repo group-join-request-repo]} ::ds/config}]
             (partial request-to-join-use-case
                      {:find-group-by-id (partial gr/find-group-by-id group-repo)
                       :find-membership-by-user (partial gr/find-membership-by-user group-repo)
                       :find-join-request (partial gjrr/find-join-request group-join-request-repo)
                       :add-join-request (partial gjrr/add-join-request group-join-request-repo)}))
           :config
           {:group-repo (ds/ref [:storage :group])
            :group-join-request-repo (ds/ref [:storage :group-join-request])}}

     :cancel-join-request-use-case
     #::ds{:start
           (fn [{{:keys [group-repo group-join-request-repo]} ::ds/config}]
             (partial cancel-join-request-use-case
                      {:find-group-by-id (partial gr/find-group-by-id group-repo)
                       :delete-join-request (partial gjrr/delete-join-request group-join-request-repo)}))
           :config
           {:group-repo (ds/ref [:storage :group])
            :group-join-request-repo (ds/ref [:storage :group-join-request])}}

     :approve-join-request-use-case
     #::ds{:start
           (fn [{{:keys [group-repo group-join-request-repo group-invitation-repo]}
                 ::ds/config}]
             (partial approve-join-request-use-case
                      {:find-group-by-id (partial gr/find-group-by-id group-repo)
                       :find-membership-by-user (partial gr/find-membership-by-user group-repo)
                       :find-join-request (partial gjrr/find-join-request group-join-request-repo)
                       :add-user-to-group (partial gr/add-user-to-group group-repo)
                       :delete-join-request (partial gjrr/delete-join-request group-join-request-repo)
                       :delete-invitation (partial gir/delete-invitation group-invitation-repo)}))
           :config
           {:group-repo (ds/ref [:storage :group])
            :group-join-request-repo (ds/ref [:storage :group-join-request])
            :group-invitation-repo (ds/ref [:storage :group-invitation])}}

     :invite-user-use-case
     #::ds{:start
           (fn [{{:keys [group-repo user-repo group-invitation-repo]} ::ds/config}]
             (partial invite-user-use-case
                      {:find-group-by-id (partial gr/find-group-by-id group-repo)
                       :find-membership-by-user (partial gr/find-membership-by-user group-repo)
                       :find-user-by-id (partial ur/find-user-by-id user-repo)
                       :find-invitation (partial gir/find-invitation group-invitation-repo)
                       :add-invitation (partial gir/add-invitation group-invitation-repo)}))
           :config
           {:group-repo (ds/ref [:storage :group])
            :user-repo (ds/ref [:storage :user])
            :group-invitation-repo (ds/ref [:storage :group-invitation])}}

     :accept-invitation-use-case
     #::ds{:start
           (fn [{{:keys [group-repo group-join-request-repo group-invitation-repo]}
                 ::ds/config}]
             (partial accept-invitation-use-case
                      {:find-group-by-id (partial gr/find-group-by-id group-repo)
                       :find-membership-by-user (partial gr/find-membership-by-user group-repo)
                       :find-invitation (partial gir/find-invitation group-invitation-repo)
                       :add-user-to-group (partial gr/add-user-to-group group-repo)
                       :delete-invitation (partial gir/delete-invitation group-invitation-repo)
                       :delete-join-request (partial gjrr/delete-join-request group-join-request-repo)}))
           :config
           {:group-repo (ds/ref [:storage :group])
            :group-join-request-repo (ds/ref [:storage :group-join-request])
            :group-invitation-repo (ds/ref [:storage :group-invitation])}}

     :decline-invitation-use-case
     #::ds{:start
           (fn [{{:keys [group-repo group-invitation-repo]} ::ds/config}]
             (partial decline-invitation-use-case
                      {:find-group-by-id (partial gr/find-group-by-id group-repo)
                       :find-membership-by-user (partial gr/find-membership-by-user group-repo)
                       :find-invitation (partial gir/find-invitation group-invitation-repo)
                       :delete-invitation (partial gir/delete-invitation group-invitation-repo)}))
           :config
           {:group-repo (ds/ref [:storage :group])
            :group-invitation-repo (ds/ref [:storage :group-invitation])}}

     :decline-join-request-use-case
     #::ds{:start
           (fn [{{:keys [group-repo group-join-request-repo]} ::ds/config}]
             (partial decline-join-request-use-case
                      {:find-group-by-id (partial gr/find-group-by-id group-repo)
                       :find-membership-by-user (partial gr/find-membership-by-user group-repo)
                       :delete-join-request (partial gjrr/delete-join-request group-join-request-repo)}))
           :config
           {:group-repo (ds/ref [:storage :group])
            :group-join-request-repo (ds/ref [:storage :group-join-request])}}

     :leave-group-use-case
     #::ds{:start
           (fn [{{:keys [group-repo]} ::ds/config}]
             (partial leave-group-use-case
                      {:find-group-by-id (partial gr/find-group-by-id group-repo)
                       :find-membership-by-user (partial gr/find-membership-by-user group-repo)
                       :remove-user-from-group (partial gr/remove-user-from-group group-repo)}))
           :config
           {:group-repo (ds/ref [:storage :group])}}

     :remove-member-use-case
     #::ds{:start
           (fn [{{:keys [group-repo]} ::ds/config}]
             (partial remove-member-use-case
                      {:find-group-by-id (partial gr/find-group-by-id group-repo)
                       :find-membership-by-user (partial gr/find-membership-by-user group-repo)
                       :remove-user-from-group (partial gr/remove-user-from-group group-repo)}))
           :config
           {:group-repo (ds/ref [:storage :group])}}

     :list-groups-use-case
     #::ds{:start
           (fn [{{:keys [location-repo group-repo]} ::ds/config}]
             (partial list-groups-use-case
                      {:list-groups (partial gr/list-groups group-repo)
                       :locations-by-id (partial lr/locations-by-id location-repo)}))
           :config
           {:group-repo (ds/ref [:storage :group])
            :location-repo (ds/ref [:storage :location])}}

     :delete-group-use-case
     #::ds{:start
           (fn [{{:keys [group-repo]} ::ds/config}]
             (partial delete-group-use-case
                      {:find-group-by-id (partial gr/find-group-by-id group-repo)
                       :find-membership-by-user (partial gr/find-membership-by-user group-repo)
                       :set-group-deleted-at (partial gr/set-group-deleted-at group-repo)}))
           :config
           {:group-repo (ds/ref [:storage :group])}}

     :reestablish-group-use-case
     #::ds{:start
           (fn [{{:keys [group-repo]} ::ds/config}]
             (partial reestablish-group-use-case
                      {:find-group-by-id (partial gr/find-group-by-id group-repo)
                       :find-membership-by-user (partial gr/find-membership-by-user group-repo)
                       :set-group-deleted-at (partial gr/set-group-deleted-at group-repo)}))
           :config
           {:group-repo (ds/ref [:storage :group])}}

     :edit-group-use-case
     #::ds{:start
           (fn [{{:keys [group-repo]} ::ds/config}]
             (partial edit-group-use-case
                      {:find-group-by-id (partial gr/find-group-by-id group-repo)
                       :find-membership-by-user (partial gr/find-membership-by-user group-repo)}))
           :config
           {:group-repo (ds/ref [:storage :group])}}

     :membership-payment-use-case
     #::ds{:start
           (fn [{{:keys [payment-repo payment-gw]} ::ds/config}]
             (partial membership-payment-use-case
                      {:membership-invoices (partial pr/membership-invoices payment-repo)
                       :add-membership-invoice (partial pr/add-membership-invoice payment-repo)
                       :create-invoice (partial pg/create-invoice payment-gw)}))
           :config
           {:payment-repo (ds/ref [:storage :payment])
            :payment-gw (ds/ref [:gateways :payment])}}

     :update-invoice-use-case
     #::ds{:start
           (fn [{{:keys [payment-repo payment-gw]} ::ds/config}]
             (partial update-invoice-use-case
                      {:db-invoice-by-label (partial pr/invoice-by-label payment-repo)
                       :ln-invoice-by-label (partial pg/invoice-by-label payment-gw)
                       :update-membership-invoice (partial pr/update-membership-invoice payment-repo)}))
           :config
           {:payment-repo (ds/ref [:storage :payment])
            :payment-gw (ds/ref [:gateways :payment])}}

     :create-post-use-case
     #::ds{:start
           (fn [{{:keys [post-repo]} ::ds/config}]
             (partial create-post-use-case
                      {:add-post (partial po-re/add-post post-repo)}))
           :config
           {:post-repo (ds/ref [:storage :post])}}

     :update-post-use-case
     #::ds{:start
           (fn [{{:keys [post-repo]} ::ds/config}]
             (partial update-post-use-case
                      {:get-post (partial po-re/get-post post-repo)
                       :update-post (partial po-re/update-post post-repo)}))
           :config
           {:post-repo (ds/ref [:storage :post])}}

     :delete-post-use-case
     #::ds{:start
           (fn [{{:keys [post-repo]} ::ds/config}]
             (partial delete-post-use-case
                      {:delete-post (partial po-re/delete-post post-repo)}))
           :config
           {:post-repo (ds/ref [:storage :post])}}

     :add-event-use-case
     #::ds{:start
           (fn [{{:keys [event-repo location-repo]} ::ds/config}]
             (partial add-event-use-case
                      {:add-event (partial er/add-event event-repo)
                       :add-location (partial lr/add-location location-repo)}))
           :config
           {:event-repo (ds/ref [:storage :event])
            :location-repo (ds/ref [:storage :location])}}

     :update-event-use-case
     #::ds{:start
           (fn [{{:keys [event-repo location-repo]} ::ds/config}]
             (partial update-event-use-case
                      {:get-event (partial er/get-event event-repo)
                       :update-event (partial er/update-event event-repo)
                       :add-location (partial lr/add-location location-repo)
                       :update-location (partial lr/update-location location-repo)}))
           :config
           {:event-repo (ds/ref [:storage :event])
            :location-repo (ds/ref [:storage :location])}}

     :list-events-use-case
     #::ds{:start
           (fn [{{:keys [event-repo]} ::ds/config}]
             (partial list-events-use-case
                      {:list-events (partial er/list-events event-repo)}))
           :config
           {:event-repo (ds/ref [:storage :event])}}

     :publish-placeables-use-case
     #::ds{:start
           (fn [{{:keys [globo]} ::ds/config}]
             (partial publish-placeables-use-case {:globo globo}))
           :config
           {:globo (ds/ref [:storage :globo-sse])}}

     :send-globo-message-use-case
     #::ds{:start
           (fn [{{:keys [globo]} ::ds/config}]
             (partial send-globo-message-use-case {:globo globo}))
           :config
           {:globo (ds/ref [:storage :globo-sse])}}

     :map-points-use-case
     #::ds{:start
           (fn [{{:keys [map-points-repo]} ::ds/config}]
             (partial map-points-use-case
                      {:map-points-repo map-points-repo
                       :clock (fn [] (java.time.LocalDateTime/now))}))
           :config
           {:map-points-repo (ds/ref [:storage :map-points])}}

     :recent-published-lessons-use-case
     #::ds{:start
           (fn [{{:keys [lesson-repo]} ::ds/config}]
             (partial recent-published-lessons-use-case
                      {:lesson-repo lesson-repo
                       :clock (fn [] (java.time.LocalDateTime/now))}))
           :config
           {:lesson-repo (ds/ref [:storage :lesson])}}

     :upload-asset-use-case
     #::ds{:start
           (fn [{{:keys [file-storage asset-repo asset-store-config]} ::ds/config}]
             (partial upload-asset-use-case
                      {:asset-store (:store file-storage)
                       :asset-repo asset-repo
                       :upload-config (:upload-config asset-store-config)
                       :public-prefix (:public-prefix file-storage)
                       :private-prefix (:private-prefix file-storage)}))
           :config
           {:file-storage (ds/ref [:storage :file-storage])
            :asset-repo (ds/ref [:storage :asset])
            :asset-store-config (ds/ref [:env :asset-store])}}}

    :app
    {:route-deps
     #::ds{:start
           (fn [{:keys [::ds/config]}]
             (merge
              {:render web-helpers/render-html
               :with-layout web-helpers/with-layout
               :with-new-layout web-helpers/with-new-layout
               :group-repo (config :group-repo)
               :group-join-request-repo (config :group-join-request-repo)
               :group-invitation-repo (config :group-invitation-repo)
               :user-repo (config :user-repo)
               :connection-repo (config :connection-repo)
               :location-repo (config :location-repo)
               :invitation-repo (config :invitation-repo)
               :post-repo (config :post-repo)
               :lesson-repo (config :lesson-repo)
               :module-repo (config :module-repo)
               :curriculum-repo (config :curriculum-repo)
               :topic-repo (config :topic-repo)
               :topic-suggestion-repo (config :topic-suggestion-repo)
               :event-repo (config :event-repo)
               :comment-repo (config :comment-repo)
               :search-repo (config :search-repo)
               :db-access (config :db-access)
               :generate-name name-generator/generate
               :file-storage (config :file-storage)
               :asset-url (:asset-url (config :file-storage))
               :asset-key (:asset-key (config :file-storage))
               :link-for-route (fn [route-name & [path-params]]
                                 (link-for-route @router-atom route-name path-params))
               :galt-url (config :galt-url)
               :btcpay-webhook-secret (config :btcpay-webhook-secret)
               :gen-uuid clj-uuid/v7
               :clock (fn [] (java.time.LocalDateTime/now))
               :find-user-by-id (partial ur/find-user-by-id (config :user-repo))
               :globo-mount-path (config :globo-mount-path)
               :globo (config :globo-sse)
               :live-connections (config :live-connections)
                :root-url (:galt-root-url config)
                :nostr-relays (:nostr-relays config)
                :generate-lnurl (partial lnurl/generate-lnurl (:galt-root-url config))
                :find-challenge (partial lc-repo/find-challenge (:login-challenge config))}
               (config :use-cases)))
           :config
           {:group-repo (ds/ref [:storage :group])
            :group-join-request-repo (ds/ref [:storage :group-join-request])
            :group-invitation-repo (ds/ref [:storage :group-invitation])
            :user-repo (ds/ref [:storage :user])
            :connection-repo (ds/ref [:storage :connection])
            :location-repo (ds/ref [:storage :location])
            :invitation-repo (ds/ref [:storage :invitation])
            :post-repo (ds/ref [:storage :post])
            :lesson-repo (ds/ref [:storage :lesson])
            :module-repo (ds/ref [:storage :module])
            :curriculum-repo (ds/ref [:storage :curriculum])
            :topic-repo (ds/ref [:storage :topic])
            :topic-suggestion-repo (ds/ref [:storage :topic-suggestion])
            :event-repo (ds/ref [:storage :event])
            :comment-repo (ds/ref [:storage :comment])
            :search-repo (ds/ref [:storage :search])
            :db-access (ds/ref [:storage :db-access])
            :file-storage (ds/ref [:storage :file-storage])
            :galt-url (ds/ref [:env :galt-root-url])
            :btcpay-webhook-secret (ds/ref [:env :btcpay-webhook-secret])
             :login-challenge (ds/ref [:storage :login-challenge])
             :galt-root-url (ds/ref [:env :galt-root-url])
             :nostr-relays (ds/ref [:env :nostr-relays])
            :globo-mount-path (ds/ref [:env :globo-mount-path])
            :globo-sse (ds/ref [:storage :globo-sse])
            :live-connections (ds/ref [:storage :live-connections])
            :use-cases (ds/ref [:use-cases])}}
      :auth/routes
      #::ds{:start
            (fn [{:keys [::ds/config]}]
              (galt.auth.external.routes/router (:route-deps config)))
            :config
            {:route-deps (ds/ref [:app :route-deps])}}
      :users/routes
     #::ds{:start
           (fn [{:keys [::ds/config]}]
             (galt.users.external.routes/router (:route-deps config)))
           :config
           {:route-deps (ds/ref [:app :route-deps])}}
     :connections/routes
     #::ds{:start
           (fn [{:keys [::ds/config]}]
             (galt.connections.external.routes/router (:route-deps config)))
           :config
           {:route-deps (ds/ref [:app :route-deps])}}
     :groups/routes
     #::ds{:start
           (fn [{:keys [::ds/config]}]
             (galt.groups.external.routes/router (:route-deps config)))
           :config
           {:route-deps (ds/ref [:app :route-deps])}}
     :locations/routes
     #::ds{:start
           (fn [{:keys [::ds/config]}]
             (galt.locations.external.routes/router (:route-deps config)))
           :config
           {:route-deps (ds/ref [:app :route-deps])}}
     :invitations/routes
     #::ds{:start
           (fn [{:keys [::ds/config]}]
             (galt.invitations.external.routes/router (:route-deps config)))
           :config
           {:route-deps (ds/ref [:app :route-deps])}}
     :payments/routes
     #::ds{:start
           (fn [{:keys [::ds/config]}]
             (galt.payments.external.routes/router (:route-deps config)))
           :config
           {:route-deps (ds/ref [:app :route-deps])}}
     :posts/routes
     #::ds{:start
           (fn [{:keys [::ds/config]}]
             (galt.posts.external.routes/router (:route-deps config)))
           :config
           {:route-deps (ds/ref [:app :route-deps])}}
     :events/routes
     #::ds{:start
           (fn [{:keys [::ds/config]}]
             (galt.events.external.routes/router (:route-deps config)))
           :config
           {:route-deps (ds/ref [:app :route-deps])}}
     :comments/routes
     #::ds{:start
           (fn [{:keys [::ds/config]}]
             (galt.comments.external.routes/router (:route-deps config)))
           :config
           {:route-deps (ds/ref [:app :route-deps])}}
     :design/routes
     #::ds{:start
           (fn [{:keys [::ds/config]}]
             (galt.design.routes/router (:route-deps config)))
           :config
           {:route-deps (ds/ref [:app :route-deps])}}
     :world-map/routes
     #::ds{:start
           (fn [{:keys [::ds/config]}]
             (galt.world-map.external.routes/router (:route-deps config)))
           :config
           {:route-deps (ds/ref [:app :route-deps])}}
     :connect/routes
     #::ds{:start
           (fn [{:keys [::ds/config]}]
             (galt.connect.external.routes/router (:route-deps config)))
           :config
           {:route-deps (ds/ref [:app :route-deps])}}
     :learn/routes
     #::ds{:start
           (fn [{:keys [::ds/config]}]
             (galt.learn.external.routes/router (:route-deps config)))
           :config
           {:route-deps (ds/ref [:app :route-deps])}}
     :router
     #::ds{:start
           (fn [{:keys [::ds/config]}]
             (let [users-router (get-in config [:users/routes])
                   connections-router (get-in config [:connections/routes])
                   groups-router (get-in config [:groups/routes])
                   locations-router (get-in config [:locations/routes])
                   invitations-router (get-in config [:invitations/routes])
                   payments-router (get-in config [:payments/routes])
                   posts-router (get-in config [:posts/routes])
                   events-router (get-in config [:events/routes])
                   comments-router (get-in config [:comments/routes])
                   design-router (get-in config [:design/routes])
                   world-map-router (get-in config [:world-map/routes])
                   connect-router (get-in config [:connect/routes])
                    learn-router (get-in config [:learn/routes])
                    auth-router (get-in config [:auth/routes])
                   route-deps (get-in config [:route-deps])
                   core-router (core.routes/router route-deps)
                   router (core.routes/merge-routers
                             users-router
                             connections-router
                             groups-router
                             locations-router
                             invitations-router
                             payments-router
                             posts-router
                             events-router
                             core-router
                             comments-router
                             design-router
                             world-map-router
                             connect-router
                              learn-router
                              auth-router)]
               (reset! router-atom router)
               router))
           :config
           {:route-deps (ds/ref [:app :route-deps])
            :users/routes (ds/ref [:app :users/routes])
            :connections/routes (ds/ref [:app :connections/routes])
            :groups/routes (ds/ref [:app :groups/routes])
            :locations/routes (ds/ref [:app :locations/routes])
            :invitations/routes (ds/ref [:app :invitations/routes])
            :payments/routes (ds/ref [:app :payments/routes])
            :posts/routes (ds/ref [:app :posts/routes])
            :events/routes (ds/ref [:app :events/routes])
            :comments/routes (ds/ref [:app :comments/routes])
            :design/routes (ds/ref [:app :design/routes])
            :world-map/routes (ds/ref [:app :world-map/routes])
            :connect/routes (ds/ref [:app :connect/routes])
             :learn/routes (ds/ref [:app :learn/routes])
             :auth/routes (ds/ref [:app :auth/routes])}}

     :route-handler
     #::ds{:start
           (fn [{:keys [::ds/config]}]
              (core.routes/handler (:session-store config)
                                   (:router config)
                                   {:max-upload-bytes (upload-body-limit (:upload-config config))
                                    :root-url (:galt-root-url config)
                                    :find-user-by-id (partial ur/find-user-by-id (:user-repo config))}))
           :config
           {:session-store (ds/ref [:storage :session-store])
            :router (ds/ref [:app :router])
             :upload-config (ds/ref [:env :asset-store :upload-config])
             :user-repo (ds/ref [:storage :user])
             :galt-root-url (ds/ref [:env :galt-root-url])}}

     :web-server
     #::ds{:start
           (fn [{:keys [::ds/config]}]
             (let [{:keys [port handler upload-config]} config]
               (web.server/start! handler {:port port
                                           :max-body (+ (upload-body-limit upload-config) (* 1024 1024))
                                           :legacy-return-value? false})))
           :stop (fn [{:keys [::ds/instance]}]
                   (web.server/stop! instance))
           :config
           {:port (ds/ref [:env :web-server-port])
            :handler (ds/ref [:app :route-handler])
             :upload-config (ds/ref [:env :asset-store :upload-config])}}}}})

(defmethod ds/named-system :base [_] system)

(defmethod ds/named-system :local
  [_]
  (println ">>> starting :local system")
  (ds/system :base {[:env] (get-config)}))

(defmethod ds/named-system :dev
  [_]
  (println ">>> starting :dev system")
  (ds/system :base {[:env] (get-config "config/dev-galt.edn")}))

(defmethod ds/named-system :staging
  [_]
  (println ">>> starting :staging system")
  (ds/system :base {[:env] (get-config "config/staging-galt.edn")}))

(defmethod ds/named-system :prod
  [_]
  (println ">>> starting :prod system")
  (ds/system :base {[:env] (get-config "config/prod-galt.edn")}))

(defn start!
  [system-or-name]
  (if (keyword? system-or-name)
    (ds/signal (ds/system system-or-name) ::ds/start)
    (ds/signal system-or-name ::ds/start)))

(defn stop! [running-system]
  (ds/signal running-system ::ds/stop))
