(ns galt.auth.domain.schnorr-test
  (:require [clojure.test :refer [deftest is testing]]
            [galt.auth.bip340-vectors :as vectors]
            [galt.auth.domain.schnorr :as schnorr]
            [galt.core.infrastructure.bitcoin.encoding :as encoding]))

(deftest verify-follows-the-bip-340-test-vectors
  (doseq [[index [pubkey message signature valid?]] (map-indexed vector vectors/verification)]
    (is (= valid? (schnorr/verify (encoding/hex-decode pubkey)
                                  (encoding/hex-decode message)
                                  (encoding/hex-decode signature)))
        (str "vector " index))))

(deftest verify-rejects-malformed-input
  (let [[pubkey message signature] (mapv encoding/hex-decode (take 3 (first vectors/verification)))]
    (testing "wrong message"
      (is (false? (schnorr/verify pubkey (encoding/hex-decode (apply str (repeat 64 "1"))) signature))))
    (testing "wrong length"
      (is (false? (schnorr/verify pubkey message (byte-array 63))))
      (is (false? (schnorr/verify pubkey message (byte-array 65))))
      (is (false? (schnorr/verify (byte-array 33) message signature))))))
