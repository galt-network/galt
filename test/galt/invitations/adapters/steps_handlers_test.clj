(ns galt.invitations.adapters.steps-handlers-test
  (:require [clojure.test :refer [deftest is]]
            [galt.invitations.adapters.steps-handlers :as steps]))

(defn- link-for-route
  [step {:keys [id]}]
  (str "/i/" id "/steps/" (name step)))

(deftest anonymous-visitors-are-sent-to-the-lightning-login
  (let [{:keys [status headers]} (steps/show-login {:link-for-route link-for-route}
                                                   {:path-params {:id "abc"}
                                                    :session {}})]
    (is (= 302 status))
    (is (= "/login/lightning?return_to=%2Fi%2Fabc%2Fsteps%2Fpayment"
           (get headers "Location")))))

(deftest signed-in-visitors-continue-to-payment
  (let [{:keys [status headers]} (steps/show-login {:link-for-route link-for-route}
                                                   {:path-params {:id "abc"}
                                                    :session {:user-id (java.util.UUID/randomUUID)}})]
    (is (= 302 status))
    (is (= "/i/abc/steps/payment" (get headers "Location")))))
