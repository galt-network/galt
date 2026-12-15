(ns galt.core.adapters.postgres-db-access
  (:require
    [galt.core.adapters.db-access :as db-access :refer [DbAccess]]
    [honey.sql :as sql]
    [next.jdbc.date-time]
    [next.jdbc :as jdbc]
    [steffan-westcott.clj-otel.api.trace.span :as span]))

(defn query [conn query-vec]
  (span/with-span! {:name "db.query"
                    :attributes {:db.system "postgresql"
                                 :db.operation "query"}}
    (println ">>> postgres-db-access/query" (sql/format query-vec))
    (->> query-vec
         (sql/format ,,,)
         (jdbc/execute! conn ,,,))))

(defn query-one [conn query-vec]
  (span/with-span! {:name "db.query-one"
                    :attributes {:db.system "postgresql"
                                 :db.operation "query-one"}}
    (println ">>> postgres-db-access/query-one" (sql/format query-vec))
    (->> query-vec
         (sql/format ,,,)
         (jdbc/execute-one! conn ,,,))))

(defrecord PostgresDbAccess [conn]
  DbAccess

  (query [_ query-vec]
    (query conn query-vec))

  (query-one [_ query-vec]
    (query-one conn query-vec))

  (in-transaction [_ callback]
    (jdbc/with-transaction [tx conn]
      (callback (partial query tx)))))

(defn new-db-access [conn]
  (PostgresDbAccess. conn))

(comment
  (sql/format {:select-distinct-on [[:users.id] :user.*]}))
