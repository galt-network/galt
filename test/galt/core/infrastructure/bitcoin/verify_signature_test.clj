(ns galt.core.infrastructure.bitcoin.verify-signature-test
  (:require [clojure.test :refer [deftest is testing]]
            [galt.core.infrastructure.bitcoin.bouncy-castle-verify :refer [verify-signature]]))

(def ^:private lud-04
  {:k1 "e2af6254a8df433264fa23f67eb8188635d15ce883e8fc020989d5f82ae6f11e"
   :key "02c3b844b8104f0c1b15c507774c9ba7fc609f58f343b9b149122e944dd20c9362"
   :sig (str "304402203767faf494f110b139293d9bab3c50e07b3bf33c463d4aa767256cd09132dc51"
             "02205821f8efacdb5c595b92ada255876d9201e126e2f31a140d44561cc1f7e9e43d")})

(deftest verify-signature-follows-the-lud-04-vector
  (is (true? (verify-signature (:k1 lud-04) (:key lud-04) (:sig lud-04))))
  (testing "a different challenge, key or signature is refused"
    (is (false? (verify-signature (apply str (repeat 64 "0")) (:key lud-04) (:sig lud-04))))
    (is (false? (verify-signature (:k1 lud-04) "03c3b844b8104f0c1b15c507774c9ba7fc609f58f343b9b149122e944dd20c9362" (:sig lud-04))))
    (is (false? (verify-signature (:k1 lud-04) (:key lud-04) (str "00" (:sig lud-04)))))))
