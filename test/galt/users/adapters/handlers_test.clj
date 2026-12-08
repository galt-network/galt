(ns galt.users.adapters.handlers-test
  (:require
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]
   [galt.auth.support :as support]
   [hiccup2.core :as h]
   [galt.locations.domain.location-repository :as location-repo]
   [galt.users.adapters.handlers :as users]))

(defn- deps
  [user-repo]
  {:user-repo user-repo
   :asset-url identity
   :asset-key identity
   :render identity
   :layout identity
   :link-for-route {:users/me "/users/me" :users.me/edit "/users/me/edit"}
   :location-repo (reify location-repo/LocationRepository
                    (find-location-by-id [_ _] nil)
                    (all-countries [_] []))})

(defn- profile-html
  [response]
  (str (h/html (get-in response [:body :content]))))

(deftest the-profile-step-can-be-skipped
  (let [stores (support/stores)
        user-id (support/seed-user stores false)
        response (users/edit-my-profile (deps (:users stores)) {:session {:user-id user-id}}) ]
    (is (= 200 (:status response)))
    (testing "the name is optional and the step can be skipped"
      (is (str/includes? (profile-html response) "Name (optional)"))
      (is (str/includes? (profile-html response) "Skip for now"))
      (is (str/includes? (profile-html response) "href=\"/users/me\"")))
    (testing "without a return_to there is no hidden field"
      (is (not (str/includes? (profile-html response) "name=\"return_to\""))))))

(deftest the-profile-step-returns-to-the-original-page
  (let [stores (support/stores)
        user-id (support/seed-user stores false)
        response (users/edit-my-profile (deps (:users stores))
                                        {:session {:user-id user-id}
                                         :query-params {"return_to" "/groups?x=1"}})]
    (is (str/includes? (profile-html response) "name=\"return_to\""))
    (is (str/includes? (profile-html response) "value=\"/groups?x=1\""))
    (is (str/includes? (profile-html response) "href=\"/groups?x=1\""))))

(deftest an-off-site-return-to-is-ignored
  (let [stores (support/stores)
        user-id (support/seed-user stores false)
        response (users/edit-my-profile (deps (:users stores))
                                        {:session {:user-id user-id}
                                         :query-params {"return_to" "https://evil.example"}})]
    (is (not (str/includes? (profile-html response) "evil.example")))
    (is (str/includes? (profile-html response) "href=\"/users/me\""))))

(deftest saving-the-profile-returns-to-a-safe-page
  (let [stores (support/stores)
        user-id (support/seed-user stores false)
        handler-deps (assoc (deps (:users stores))
                            :update-user-use-case (fn [_] [:ok {}]))]
    (testing "the original page when it is a local path"
      (let [response (users/update-my-profile handler-deps
                                              {:session {:user-id user-id}
                                               :params {:return_to "/groups?x=1" :latitude "1.0" :longitude "2.0" :city-id "1"}})]
        (is (= 303 (:status response)))
        (is (= "/groups?x=1" (get-in response [:headers "Location"])))))
    (testing "the profile page otherwise"
      (let [response (users/update-my-profile handler-deps
                                              {:session {:user-id user-id}
                                               :params {:return_to "https://evil.example" :latitude "1.0" :longitude "2.0" :city-id "1"}})]
        (is (= 303 (:status response)))
        (is (= "/users/me" (get-in response [:headers "Location"])))))))
