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
      (is (str/includes? sql "array['learn_modules', 'learn_curricula']"))
      (is (= 1 (count (re-seq #"regexp_replace\(" sql))))
      (is (str/includes? sql "when 'learn_modules' then 'module'"))
      (is (str/includes? sql "else 'curriculum'"))
      (is (str/includes? sql "candidate <> 'admin'"))
      (is (str/includes? sql "|| '-' || suffix"))
      (is (str/includes? sql "execute format('update %i set slug = $1 where id = $2', target_table)")))
    (testing "not null and per-kind uniqueness come after the backfill for both tables"
      (is (< (str/index-of sql "execute format('update %i set slug = $1 where id = $2', target_table)")
             (str/index-of sql "execute format('alter table %i alter column slug set not null', target_table)")))
      (is (str/includes? sql "execute format('alter table %i alter column slug set not null', target_table)"))
      (is (str/includes? sql "execute format('alter table %i add constraint %i unique (slug)', target_table, target_table || '_slug_key')")))))

(deftest the-down-migration-drops-slug-constraints-and-columns
  (let [sql (migration "down")]
    (is (str/includes? sql "drop constraint if exists learn_modules_slug_key"))
    (is (str/includes? sql "drop constraint if exists learn_curricula_slug_key"))
    (is (str/includes? sql "drop column if exists slug"))))
