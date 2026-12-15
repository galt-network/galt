(ns galt.core.adapters.sse-helpers-test
  (:require
   [clojure.test :refer [deftest is]]
   [galt.core.adapters.sse-helpers :as sse]
   [starfederation.datastar.clojure.adapter.http-kit :as http-kit]))

(deftest sse-response-includes-status-test
  (with-redefs [http-kit/->sse-response (fn [_ _] {:body :channel})]
    (is (= 200 (:status (sse/sse-response {} {}))))
    (with-redefs [http-kit/->sse-response (fn [_ _] {:body :channel})]
      (is (= 202 (:status (sse/sse-response {} {:status 202})))))))
