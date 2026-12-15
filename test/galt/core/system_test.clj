(ns galt.core.system-test
  (:require
    [clojure.java.io :as io]
    [clojure.test :refer [deftest is]]
    [galt.core.system :as system]))

(deftest read-dotenv-test
  (let [path (str (System/getProperty "java.io.tmpdir") "/galt-dotenv-" (System/nanoTime))]
    (spit path "\n# comment\nFOO=bar\nBAZ=a=b\nnot a line\n")
    (try
      (is (= {"FOO" "bar" "BAZ" "a=b"} (system/read-dotenv path)))
      (is (= {} (system/read-dotenv (str path "-missing"))))
      (finally
        (io/delete-file path true)))))

(deftest otel-config-test
  (let [env {"GALT_OTEL_ENABLED" " true "
             "GALT_OTEL_ENDPOINT" " https://logs.lab.mad.is/api/default "
             "GALT_OTEL_AUTH" " Basic abc "
             "GALT_ENV" "staging"}
        lookup (fn [k] (get env k))]
    (is (= {:enabled true
            :endpoint "https://logs.lab.mad.is/api/default"
            :auth "Basic abc"
            :env "staging"}
           (system/otel-config lookup)))
    (is (= {:enabled false :endpoint nil :auth nil :env "local"}
           (system/otel-config (constantly nil))))))
