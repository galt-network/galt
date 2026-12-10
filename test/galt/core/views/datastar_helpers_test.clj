(ns galt.core.views.datastar-helpers-test
  (:require
    [charred.api :as charred]
    [clojure.string :as str]
    [clojure.test :refer [deftest is]]
    [galt.core.views.datastar-helpers :refer [js-literal js-regex]]))

(deftest strings-are-json-encoded-and-safe
  (let [payload "a'b\"c\\d\ne\rf\u2028g\u2029h"
        encoded (js-literal payload)]
    (is (= payload (charred/read-json encoded)))
    (is (not (str/includes? encoded "'")))
    (is (not (str/includes? encoded "\u2028")))
    (is (not (str/includes? encoded "\u2029")))))

(deftest regex-values-carry-an-explicit-marker
  (is (= "{\"filterSignals\": {\"excludeThings\": /files/}}"
         (js-literal {:filter-signals {:exclude-things (js-regex "/files/")}}))))
