(ns galt.users.adapters.user-handles-migration-test
  (:require
   [clojure.java.io :as io]
   [clojure.string :as str]
   [clojure.test :refer [deftest is]]))

(defn- migration
  [direction]
  (str/lower-case (slurp (io/resource (str "migrations/20261212120000-user-handles." direction ".sql")))))

(deftest the-up-migration-renames-and-indexes-user-handles
  (let [sql (migration "up")]
    (is (str/includes? sql "alter table users rename column slug to handle"))
    (is (str/includes? sql "drop constraint if exists users_slug_key"))
    (is (str/includes? sql "update users set handle = null where handle = ''"))
    (is (str/includes? sql "create unique index users_handle_lower_key on users (lower(handle)) where handle is not null"))
    (is (< (str/index-of sql "update users set handle = null")
           (str/index-of sql "create unique index users_handle_lower_key"))
        "empty strings are normalised before the unique index is built")))

(deftest the-down-migration-restores-the-slug-column
  (let [sql (migration "down")]
    (is (str/includes? sql "drop index if exists users_handle_lower_key"))
    (is (str/includes? sql "alter table users rename column handle to slug"))
    (is (str/includes? sql "add constraint users_slug_key unique (slug)"))))
