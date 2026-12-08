(ns galt.auth.domain.nostr-event-test
  (:require [clojure.test :refer [deftest is testing]]
            [galt.auth.domain.nostr-event :as event]
            [galt.auth.support :as support :refer [alice bob]]))

(def ^:private vector
  {:pubkey "79be667ef9dcbbac55a06295ce870b07029bfcdb2dce28d959f2815b16f81798"
   :created_at 1700000000
   :kind 22242
   :tags [["relay" "https://galt.is"]]
   :content "Sí, señor 😀"})

(deftest event-id-is-canonical-nip-01-json
  (is (= "15a00f4eb295b99c89d84ef9e403c4c54c6d8040eb9b1d9f4de92f70e1c77178"
         (event/event-id vector)))
  (is (= "eece5f57ba4f14a20f05ac4ac78a8aed3f3b47b5a5e4b6daa94c6b14e3252052"
         (event/event-id (assoc vector :content "He said \"hi\" \\ and left")))))

(deftest verified-pubkey-follows-the-login-event-rules
  (let [now 1700000000000
        valid (support/nostr-auth-event alice {:challenge (:content vector)
                                               :created-at (:created_at vector)
                                               :relay "https://galt.is"})]
    (is (= (:nostr alice) (event/verified-pubkey valid (:content vector) now)))
    (testing "the event has to be a fresh, signed login event with the Challenge as content"
      (is (nil? (event/verified-pubkey (assoc valid :kind 1) (:content vector) now)))
      (is (nil? (event/verified-pubkey (assoc valid :content "another") (:content vector) now)))
      (is (nil? (event/verified-pubkey (assoc valid :created_at (- (:created_at valid) 301)) (:content vector) now)))
      (is (nil? (event/verified-pubkey (assoc valid :created_at (+ (:created_at valid) 301)) (:content vector) now)))
      (is (nil? (event/verified-pubkey (update valid :id #(str "0" (subs % 1))) (:content vector) now)))
      (is (nil? (event/verified-pubkey (update valid :sig #(str "0" (subs % 1))) (:content vector) now)))
      (is (nil? (event/verified-pubkey (assoc valid :pubkey (:nostr bob)) (:content vector) now)))
      (is (nil? (event/verified-pubkey (dissoc valid :tags) (:content vector) now))))))
