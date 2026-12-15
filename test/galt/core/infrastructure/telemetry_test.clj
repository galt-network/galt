(ns galt.core.infrastructure.telemetry-test
  (:require
   [clojure.test :refer [deftest is testing]]
   [galt.core.infrastructure.telemetry :as telemetry]))

(deftest normalize-endpoint-test
  (testing "base and signal endpoints normalize to the org base"
    (is (= "https://logs.lab.mad.is/api/default"
           (telemetry/normalize-endpoint "https://logs.lab.mad.is/api/default/")))
    (is (= "https://logs.lab.mad.is/api/default"
           (telemetry/normalize-endpoint " https://logs.lab.mad.is/api/default/v1/logs ")))
    (is (= "https://logs.lab.mad.is/api/default"
           (telemetry/normalize-endpoint "https://logs.lab.mad.is/api/default/v1/traces")))))

(deftest endpoint-url-test
  (is (= "https://logs.lab.mad.is/api/default/v1/traces"
         (telemetry/endpoint-url "https://logs.lab.mad.is/api/default/" "traces")))
  (is (= "https://logs.lab.mad.is/api/default/v1/logs"
         (telemetry/endpoint-url "https://logs.lab.mad.is/api/default/v1/logs" "logs"))))

(deftest auth-header-test
  (is (= "Basic abc" (telemetry/auth-header "Basic abc")))
  (is (= "Bearer xyz" (telemetry/auth-header "Bearer xyz")))
  (is (= "Basic abc" (telemetry/auth-header "abc")))
  (is (= "Basic abc" (telemetry/auth-header "  abc  "))))

(deftest stream-headers-test
  (is (= {"Authorization" "Basic abc"
          "stream-name" "galt_logs"}
         (telemetry/stream-headers "abc" "galt_logs")))
  (is (= {"Authorization" "Basic abc"
          "stream-name" "galt_traces"}
         (telemetry/stream-headers "Basic abc" "galt_traces"))))

(deftest stream-name-test
  (is (= "galt_traces_dev" (telemetry/stream-name "dev" "traces")))
  (is (= "galt_logs_staging" (telemetry/stream-name "staging" "logs")))
  (is (= "galt_traces_local" (telemetry/stream-name "local" "traces"))))

(deftest enabled-test
  (is (false? (telemetry/enabled? {:enabled false :endpoint "https://x" :auth "a"})))
  (is (false? (telemetry/enabled? {:enabled true :endpoint nil :auth "a"})))
  (is (false? (telemetry/enabled? {:enabled true :endpoint "https://x" :auth " "})))
  (is (true? (telemetry/enabled? {:enabled true :endpoint "https://x" :auth "a"}))))

(deftest disabled-start-is-a-noop-test
  (is (nil? (telemetry/start! {:enabled false})))
  (is (nil? (telemetry/stop! nil))))
