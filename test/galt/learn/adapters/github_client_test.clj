(ns galt.learn.adapters.github-client-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [galt.learn.adapters.github-client :as adapter]
            [galt.learn.domain.github-client :as github-client])
  (:import (java.io ByteArrayInputStream)))

(defn- stream
  [s]
  (ByteArrayInputStream. (.getBytes ^String s "UTF-8")))

(deftest resolve-ref-uses-public-github-metadata-without-auth
  (let [calls (atom [])
        client (adapter/new-github-client
                (fn [opts]
                  (swap! calls conj opts)
                  {:status 200 :body "{\"sha\":\"abc123\"}"}))]
    (is (= {:sha "abc123"}
           (github-client/resolve-ref client "acme" "learn" "feature/import")))
    (let [call (first @calls)]
      (is (= "https://api.github.com/repos/acme/learn/commits/feature%2Fimport"
             (:url call)))
      (is (= :get (:method call)))
      (is (nil? (get-in call [:headers "Authorization"])))
      (is (nil? (get-in call [:headers "authorization"])))
      (is (some? (get-in call [:headers "User-Agent"]))))))

(deftest resolve-ref-maps-failures
  (doseq [[label response expected]
          [["not found" {:status 404 :body "{}"} {:error :not-found}]
           ["unprocessable" {:status 422 :body "{}"} {:error :not-found}]
           ["rate limit header" {:status 403 :headers {:x-ratelimit-remaining "0"} :body "{}"}
            {:error :rate-limited}]
           ["rate limit body" {:status 403 :body "API rate limit exceeded"} {:error :rate-limited}]
           ["too many requests" {:status 429 :body "{}"} {:error :rate-limited}]
           ["network" {:error (java.io.IOException. "boom")} {:error :network}]
           ["server" {:status 500 :body "oops"} {:error :server}]]]
    (testing label
      (let [client (adapter/new-github-client (fn [_] response))]
        (is (= expected (github-client/resolve-ref client "acme" "learn" "main")))))))

(deftest fetch-file-streams-public-raw-file-and-enforces-limit
  (let [calls (atom [])
        client (adapter/new-github-client
                (fn [opts]
                  (swap! calls conj opts)
                  {:status 200
                   :headers {:content-type "image/png"}
                   :body (stream "png-bytes")}))]
    (let [fetched (github-client/fetch-file client {:owner "acme" :repo "learn"
                                                    :sha "abc123" :path "packages/sound money/assets/thumb.png"
                                                    :max-bytes 100})]
      (is (= "png-bytes"
             (String. ^bytes (:bytes fetched) "UTF-8")))
      (is (= 9 (:size fetched)))
      (is (= "image/png" (:content-type fetched))))
    (let [call (first @calls)]
      (is (= "https://raw.githubusercontent.com/acme/learn/abc123/packages/sound%20money/assets/thumb.png"
             (:url call)))
      (is (= :stream (:as call)))
      (is (nil? (get-in call [:headers "Authorization"])))
      (is (some? (get-in call [:headers "User-Agent"]))))))

(deftest fetch-file-aborts-over-limit-and-maps-failures
  (let [client (adapter/new-github-client
                (fn [_] {:status 200 :body (stream "0123456789")}))]
    (is (= {:error :too-large}
           (github-client/fetch-file client {:owner "acme" :repo "learn" :sha "abc"
                                             :path "a.png" :max-bytes 5}))))
  (doseq [[label response expected]
          [["not found" {:status 404 :body (stream "")} {:error :not-found}]
           ["network" {:error (java.io.IOException. "boom")} {:error :network}]
           ["rate limit" {:status 403 :headers {:x-ratelimit-remaining "0"} :body (stream "")}
            {:error :rate-limited}]
           ["server" {:status 502 :body (stream "")} {:error :server}]]]
    (testing label
      (let [client (adapter/new-github-client (fn [_] response))]
        (is (= expected (github-client/fetch-file client {:owner "acme" :repo "learn"
                                                          :sha "abc" :path "a.png"
                                                          :max-bytes 100})))))))
