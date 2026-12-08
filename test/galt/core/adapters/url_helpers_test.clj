(ns galt.core.adapters.url-helpers-test
  (:require
    [clojure.test :refer [deftest is]]
    [galt.core.adapters.url-helpers :refer [add-query-params safe-return-to]]))


(deftest add-query-params-test
  (is (= "/hello?q=wut&return-to=%2Fusers%2Fme"
         (-> "/hello?q=wut"
             (add-query-params ,,, {:return-to "/users/me"})))))

(deftest safe-return-to-keeps-paths-and-drops-other-origins
  (is (= "/" (safe-return-to "/")))
  (is (= "/groups?x=1" (safe-return-to "/groups?x=1")))
  (is (nil? (safe-return-to "//evil.example")))
  (is (nil? (safe-return-to "https://evil.example")))
  (is (nil? (safe-return-to " /groups")))
  (is (nil? (safe-return-to nil))))
