(ns galt.core.infrastructure.db-migrations
  (:require
    [next.jdbc :as jdbc]
    [migratus.core :as migratus]))

(def database-name (or (System/getenv "MIGRATUS_DATABASE") "galt_dev"))
(def database-user (or (System/getenv "MIGRATUS_USER") "galt"))
(def database-pass (or (System/getenv "MIGRATUS_PASSWORD") "galtpass"))

(defn datasource-config
  ([] (datasource-config database-name))
  ([db-name] (datasource-config db-name nil))
  ([db-name {:keys [host port]}]
   {:jdbcUrl (str "jdbc:postgresql://" (or host (System/getenv "DB_HOST") "localhost")
                 ":" (or port (System/getenv "DB_PORT") "5432")
                 "/" db-name)
    :user database-user
    :password database-pass}))

(defn get-datasource
  [config]
  (jdbc/get-datasource config))

(def ^:private base-config
  {:store                :database
   :migration-dir        "migrations/"
   :init-script          "init.sql" ;script should be located in the :migration-dir path
   :init-in-transaction? false
   ;init.sql placeholders; migratus fills them from the environment only
   :properties           {:map {:migratus {:database database-name
                                           :user      database-user}}}})

(defn migration-config
  ([db-name] (migration-config db-name nil))
  ([db-name settings]
   (assoc base-config :db {:datasource (get-datasource (datasource-config db-name settings))})))

(def config (migration-config database-name))

(def init-config (migration-config "postgres"))

(defn init!
  ([] (init! nil))
  ([settings]
   (try
     (migratus/init (migration-config "postgres" settings))
     (catch java.sql.SQLException e
       (if (= "42P04" (.getSQLState e))
         (println "database already exists; skipping init")
         (throw e))))))

(defn migrate!
  ([] (migrate! nil))
  ([settings] (migratus/migrate (migration-config database-name settings))))

(comment
  (migratus/init init-config)

  ; create new migration files (.up & .down)
  (migratus/create config "use-user-id-as-member-id")

  (migratus/pending-list config)
  ;apply pending migrations
  (migratus/migrate config)

  ;rollback the migration with the latest timestamp
  (migratus/rollback config)

  ;bring up migrations matching the ids
  (migratus/up config 20250830152849)
  (migratus/up config 20250915223524)

  ;bring down migrations matching the ids
  (migratus/down config 20250830152849)
  (migratus/down config 20250915223524)
  )
