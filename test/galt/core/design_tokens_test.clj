(ns galt.core.design-tokens-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is]]))

(def ^:private theme-source (slurp "resources/css/tailwind.css"))

(deftest font-stacks-fall-back-to-generic-families
  (let [stacks (re-seq #"(?m)^  --font-[a-z-]+: ([^;]+);" theme-source)]
    (is (= 10 (count stacks)))
    (doseq [[_ stack] stacks]
      (is (str/includes? stack ", "))
      (is (re-find #", (sans-serif|serif|monospace)$" stack)))))

(deftest radii-are-the-screen-values
  (is (str/includes? theme-source "  --radius: 0.125rem;"))
  (is (str/includes? theme-source "  --radius-lg: 0.25rem;"))
  (is (str/includes? theme-source "  --radius-xl: 0.5rem;")))
