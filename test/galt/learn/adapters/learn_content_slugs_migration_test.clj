(ns galt.learn.adapters.learn-content-slugs-migration-test
  (:require
   [clojure.java.io :as io]
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]))

(defn- migration
  [direction]
  (str/lower-case
   (slurp (io/resource (str "migrations/20261215120000-add-learn-content-slugs."
                            direction ".sql")))))

(deftest the-up-migration-adds-and-backfills-slugs-before-constraining-them
  (let [sql (migration "up")]
    (testing "both kinds gain a slug column"
      (is (str/includes? sql "alter table learn_modules add column slug text"))
      (is (str/includes? sql "alter table learn_curricula add column slug text")))
    (testing "existing rows get lowercase hyphenated slugs from titles with a fallback and suffix"
      (is (str/includes? sql "update learn_modules set slug = candidate"))
      (is (str/includes? sql "update learn_curricula set slug = candidate"))
      (is (str/includes? sql "regexp_replace(lower("))
      (is (str/includes? sql "base_slug := 'module'"))
      (is (str/includes? sql "base_slug := 'curriculum'"))
      (is (str/includes? sql "candidate = 'admin'"))
      (is (str/includes? sql "|| '-' || suffix")))
    (testing "not null and per-kind uniqueness come after the backfill"
      (is (< (str/index-of sql "update learn_modules set slug = candidate")
             (str/index-of sql "alter table learn_modules alter column slug set not null")))
      (is (< (str/index-of sql "update learn_curricula set slug = candidate")
             (str/index-of sql "alter table learn_curricula alter column slug set not null")))
      (is (str/includes? sql "alter table learn_modules alter column slug set not null"))
      (is (str/includes? sql "alter table learn_curricula alter column slug set not null"))
      (is (str/includes? sql "add constraint learn_modules_slug_key unique (slug)"))
      (is (str/includes? sql "add constraint learn_curricula_slug_key unique (slug)")))))

(deftest the-down-migration-drops-slug-constraints-and-columns
  (let [sql (migration "down")]
    (is (str/includes? sql "drop constraint if exists learn_modules_slug_key"))
    (is (str/includes? sql "drop constraint if exists learn_curricula_slug_key"))
    (is (str/includes? sql "drop column if exists slug"))))
