(ns galt.learn.adapters.learn-lesson-markdown-images-migration-test
  (:require
   [clojure.java.io :as io]
   [clojure.string :as str]
   [clojure.test :refer [deftest is]]))

(defn- migration
  [direction]
  (str/lower-case
   (slurp (io/resource (str "migrations/20261215130000-add-lesson-markdown-images."
                            direction ".sql")))))

(deftest the-up-migration-adds-the-markdown-images-column
  (is (str/includes? (migration "up")
                     "alter table learn_lessons add column markdown_images")))

(deftest the-down-migration-drops-the-markdown-images-column
  (is (str/includes? (migration "down")
                     "alter table learn_lessons drop column if exists markdown_images")))
