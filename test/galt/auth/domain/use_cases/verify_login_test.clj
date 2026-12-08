(ns galt.auth.domain.use-cases.verify-login-test
  (:require
   [clojure.test :refer [deftest is]]
   [galt.auth.domain.use-cases.issue-challenge :as issue-challenge]
   [galt.auth.domain.use-cases.verify-login :as verify-login]
   [galt.auth.support :as support :refer [alice]]
   [galt.core.infrastructure.bitcoin.bouncy-castle-verify :as bitcoin]
   [galt.core.infrastructure.bitcoin.lnurl :as lnurl]))

(defn- use-cases
  [{:keys [challenges identities users]}]
  {:challenges challenges
   :identities identities
   :users users
   :gen-id (fn [] (random-uuid))
   :generate-challenge lnurl/random-hex
   :admin-keys #{}
   :verify-signature bitcoin/verify-signature})

(deftest lightning-login-does-not-need-an-injected-clock
  (let [stores (support/stores)
        deps (use-cases stores)
        [_ {:keys [challenge]}] (issue-challenge/issue-challenge-use-case
                                 deps
                                 {:method :lightning :purpose :login :session-key "session"})]
    (let [[status] (verify-login/verify-lightning-login-use-case
                    deps
                    {:k1 challenge
                     :key (:lightning alice)
                     :sig (support/lightning-sign alice challenge)})]
      (is (= :ok status)))
    (is (= 1 (count @(:rows (:users stores)))))))
