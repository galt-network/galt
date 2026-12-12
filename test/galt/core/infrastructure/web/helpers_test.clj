(ns galt.core.infrastructure.web.helpers-test
  (:require
   [clojure.test :refer [deftest is testing]]
   [galt.core.infrastructure.web.helpers :as helpers]))

(def ^:private uuid #uuid "01900000-0000-7000-8000-000000000201")

(deftest safe-parse-uuid-parses-valid-values
  (testing "a UUID passes through"
    (is (= uuid (helpers/safe-parse-uuid uuid))))
  (testing "a string UUID is trimmed and parsed"
    (is (= uuid (helpers/safe-parse-uuid (str " " uuid " "))))))

(deftest safe-parse-uuid-rejects-invalid-values
  (doseq [value [nil "" "   " "not-a-uuid" 42 :uuid]]
    (is (nil? (helpers/safe-parse-uuid value)) (pr-str value))))
