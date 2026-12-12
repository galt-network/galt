(ns galt.users.adapters.handlers-test
  (:require
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]
   [galt.auth.support :as support]
   [hiccup2.core :as h]
   [galt.locations.domain.location-repository :as location-repo]
   [galt.users.adapters.handlers :as users]
   [galt.users.domain.use-cases.complete-profile :as complete-profile]
   [galt.users.domain.user-repository :as ur]))

(defn- deps
  [user-repo]
  {:user-repo user-repo
   :asset-url identity
   :asset-key identity
   :render identity
   :layout identity
   :link-for-route {:users/me "/users/me"
                    :users.me/edit "/users/me/edit"
                    :users.me/welcome "/users/me/welcome"}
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

(defn- completion-deps
  [user-repo]
  (assoc (deps user-repo)
         :complete-profile-use-case
         (partial complete-profile/complete-profile-use-case
                  {:update-user (partial ur/update-user user-repo)})))

(deftest the-profile-completion-step-shows-only-the-lightweight-form
  (let [stores (support/stores)
        user-id (support/seed-user stores false)
        _ (ur/update-user (:users stores) user-id
                          {:name "Spotless Source"
                           :handle "SpotlessSource"
                           :description "Old bio"
                           :location-id 7})
        response (users/show-profile-completion (completion-deps (:users stores))
                                                {:session {:user-id user-id}
                                                 :query-params {"return_to" "/groups?x=1"}})
        body (profile-html response)]
    (is (= 200 (:status response)))
    (testing "the generated name, avatar and bio are pre-filled"
      (is (str/includes? body "value=\"Spotless Source\""))
      (is (str/includes? body "src=\"/assets/images/default-user-avatar.png\""))
      (is (str/includes? body "Old bio")))
    (testing "the optional avatar hint and footer match the design"
      (is (str/includes? body "Square JPG or PNG, optional"))
      (is (str/includes? body "You can change this later in settings")))
    (testing "there is no Handle or Location field"
      (is (not (str/includes? body "name=\"user-handle\"")))
      (is (not (str/includes? body "name=\"location-name\""))))
    (testing "the safe original destination is kept"
      (is (str/includes? body "href=\"/groups?x=1\""))
      (is (str/includes? body "name=\"return_to\""))
      (is (str/includes? body "value=\"/groups?x=1\"")))
    (testing "the completion page is an auth page"
      (is (str/includes? body "Save &amp; Continue"))
      (is (str/includes? body "Skip for now")))))

(deftest the-profile-completion-step-ignores-an-off-site-return-to
  (let [stores (support/stores)
        user-id (support/seed-user stores false)
        response (users/show-profile-completion (completion-deps (:users stores))
                                                {:session {:user-id user-id}
                                                 :query-params {"return_to" "https://evil.example"}})
        body (profile-html response)]
    (is (= 200 (:status response)))
    (is (not (str/includes? body "evil.example")))
    (is (str/includes? body "href=\"/\""))
    (is (not (str/includes? body "name=\"return_to\"")))))

(deftest saving-the-profile-completion-updates-only-the-three-fields
  (let [stores (support/stores)
        user-id (support/seed-user stores false)
        user-repo (:users stores)
        _ (ur/update-user user-repo user-id
                          {:name "Generated Name"
                           :handle "GeneratedName"
                           :description "Old bio"
                           :location-id 7})
        response (users/update-profile-completion
                  (completion-deps user-repo)
                  {:session {:user-id user-id}
                   :params {:user-name "  New Name  "
                            :user-description "  New bio  "
                            :uploaded-url "http://localhost:8081/files/public/new.png"
                            :return_to "/groups?x=1"}})
        saved (ur/find-user-by-id user-repo user-id)]
    (is (= 303 (:status response)))
    (is (= "/groups?x=1" (get-in response [:headers "Location"])))
    (is (= "New Name" (:name saved)))
    (is (= "New bio" (:description saved)))
    (is (= "http://localhost:8081/files/public/new.png" (:avatar saved)))
    (testing "the derived Handle and the Location are untouched"
      (is (= "GeneratedName" (:handle saved)))
      (is (= 7 (:location-id saved))))))

(deftest saving-the-profile-completion-falls-back-to-the-root
  (let [stores (support/stores)
        user-id (support/seed-user stores false)
        user-repo (:users stores)
        _ (ur/update-user user-repo user-id {:name "Generated Name"})
        response (users/update-profile-completion
                  (completion-deps user-repo)
                  {:session {:user-id user-id}
                   :params {:user-name "Sovereign Reader"
                            :return_to "https://evil.example"}})]
    (is (= 303 (:status response)))
    (is (= "/" (get-in response [:headers "Location"])))))

(deftest an-invalid-display-name-is-a-422-with-the-inputs-preserved
  (let [stores (support/stores)
        user-id (support/seed-user stores false)
        user-repo (:users stores)
        _ (ur/update-user user-repo user-id
                          {:name "Generated Name"
                           :handle "GeneratedName"
                           :location-id 7})
        long-name (apply str (repeat 43 "a"))]
    (doseq [name ["ab" long-name]]
      (testing (str "name of " (count name) " characters")
        (let [response (users/update-profile-completion
                        (completion-deps user-repo)
                        {:session {:user-id user-id}
                         :params {:user-name name
                                  :user-description "<script>alert(1)</script>"
                                  :return_to "/groups?x=1"}})
              body (profile-html response)
              saved (ur/find-user-by-id user-repo user-id)]
          (is (= 422 (:status response)))
          (is (str/includes? body "border-status-error"))
          (is (str/includes? body "aria-invalid=\"true\""))
          (is (str/includes? body "role=\"alert\""))
          (is (str/includes? body "Name must be 3 to 42 characters."))
          (is (str/includes? body "&lt;script&gt;alert(1)&lt;/script&gt;"))
          (is (not (str/includes? body "<script>alert(1)</script>")))
          (is (str/includes? body (str "value=\"" name "\"")))
          (testing "nothing was saved"
            (is (= "Generated Name" (:name saved)))
            (is (= "GeneratedName" (:handle saved)))
            (is (= 7 (:location-id saved)))))))))
