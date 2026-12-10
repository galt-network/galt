(ns galt.core.adr-test
  (:require
    [clojure.java.io :as io]
    [clojure.string :as str]
    [clojure.test :refer [deftest is]]))

(def ^:private new-adr
  "docs/adr/0006-every-map-plots-its-hits-at-their-locations.md")

(def ^:private old-adr
  "docs/adr/0004-maps-never-plot-a-users-position.md")

(deftest maps-plot-their-hits-at-their-locations
  (is (.exists (io/file new-adr)))
  (is (not (.exists (io/file old-adr))))
  (let [text (slurp new-adr)]
    (is (str/includes? text "Every map plots a Group or Event at its own Location"))
    (is (str/includes? text "Connect also plots each User at their Location"))
    (is (str/includes? text "unnamed per-city counts"))
    (is (str/includes? text "## Considered Options"))))
