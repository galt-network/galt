(ns galt.users.adapters.handlers-test
  (:require
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]
   [galt.auth.support :as support]
   [galt.core.adapters.sse-helpers :as sse]
   [galt.core.infrastructure.web.helpers :refer [->json]]
   [galt.locations.domain.location-repository :as lr]
   [galt.locations.domain.resolve-location :as resolve-location]
   [galt.users.adapters.handlers :as users]
   [galt.users.domain.use-cases.complete-profile :as complete-profile]
   [galt.users.domain.use-cases.update-user :as update-user]
   [galt.users.domain.user-repository :as ur]
   [hiccup2.core :as h]
   [ring.middleware.params :refer [wrap-params]]
   [ring.mock.request :as mock]))

(def ^:private country
  {:code "EE" :emoji "🇪🇪" :name "Estonia" :latitude 58.5953 :longitude 25.0136})

(def ^:private tartu
  {:id 42 :name "Tartu" :country-code "EE" :latitude 58.3776 :longitude 26.7290})

(defn- location-repo
  [locations]
  (let [next-id (atom 100)]
    (reify lr/LocationRepository
      (find-city-by-id [_ id] (when (= 42 id) tartu))
      (all-countries [_] [country])
      (find-country-by-code [_ code] (when (= "EE" code) country))
      (find-location-by-id [_ id] (get @locations id))
      (add-location [_ location]
        (let [id (swap! next-id inc)]
          (swap! locations assoc id (assoc location :id id))
          (get @locations id)))
      (update-location [_ id attributes]
        (swap! locations update id merge attributes)
        (get @locations id)))))

(defn- asset-key
  [value]
  (when-not (str/blank? value) value))

(defn- full-deps
  [user-repo location-repo]
  {:user-repo user-repo
   :asset-url identity
   :asset-key asset-key
   :render identity
   :layout identity
   :link-for-route {:users/me "/users/me"
                    :users.me/edit "/users/me/edit"
                    :users.me/welcome "/users/me/welcome"
                    :users.me/handle-check "/users/me/handle-check"}
   :location-repo location-repo
   :update-user-use-case
   (partial update-user/update-user-use-case
            {:find-user-by-id (partial ur/find-user-by-id user-repo)
             :update-user (partial ur/update-user user-repo)
             :add-location (partial lr/add-location location-repo)
             :update-location (partial lr/update-location location-repo)
             :resolve-location (partial resolve-location/resolve-location location-repo)
             :handle-available? (partial ur/handle-available? user-repo)})})

(defn- store
  []
  (let [stores (support/stores)
        locations (atom {})]
    {:stores stores
     :user-repo (:users stores)
     :locations locations
     :deps (full-deps (:users stores) (location-repo locations))}))

(defn- add-user!
  [user-repo attributes]
  (let [user-id (random-uuid)]
    (ur/add-user user-repo (merge {:id user-id} attributes))
    user-id))

(defn- profile-html
  [response]
  (str (h/html (get-in response [:body :content]))))

(defn- get-edit
  [deps user-id]
  (users/edit-my-profile deps {:session {:user-id user-id}}))

(defn- put-edit
  [deps user-id params]
  (users/update-my-profile deps {:session {:user-id user-id} :params params}))

(defn- capture-sse
  [_req send-cb]
  (let [sent (atom [])]
    (send-cb (fn [& args] (swap! sent conj (vec args))))
    {:status 200 :body @sent}))

(defn- datastar-handle-request
  [handle user-id]
  (-> (mock/request :get "/users/me/handle-check")
      (assoc :session {:user-id user-id})
      (mock/header "datastar-request" "true")
      (mock/query-string {"datastar" (->json {:handle handle})})))

(defn- sent-signals
  [response]
  (->> (:body response)
       (filter #(= :signals (first %)))
       (map second)
       (reduce merge {})))

(defn- call-handle-check
  [deps req]
  ((wrap-params (fn [request] (users/check-handle deps request))) req))

(deftest the-profile-editor-renders-the-full-stitch-form
  (let [{:keys [deps user-repo]}
        (store)
        user-id (add-user! user-repo {:name "Spotless Source"
                                      :handle "SpotlessSource"})
        response (get-edit deps user-id)
        body (profile-html response)]
    (is (= 200 (:status response)))
    (testing "page head"
      (is (str/includes? body "Back to Profile"))
      (is (str/includes? body "href=\"/users/me\""))
      (is (str/includes? body "Edit Profile")))
    (testing "avatar controls"
      (is (str/includes? body "Upload New Avatar"))
      (is (str/includes? body "Remove"))
      (is (str/includes? body "src=\"/assets/images/default-user-avatar.png\""))
      (is (str/includes? body "/files?module=avatar&amp;as=avatarUrl"))
      (is (str/includes? body "$avatarUrl = "))
      (is (str/includes? body "document.getElementById(&apos;avatar-input&apos;)")))
    (testing "name with live counter"
      (is (str/includes? body "value=\"Spotless Source\""))
      (is (str/includes? body "name=\"user-name\""))
      (is (str/includes? body "$name.trim().length"))
      (is (str/includes? body "/ 42"))
      (is (str/includes? body "data-class:text-status-error=\"$nameError\"")))
    (testing "handle with an @ prefix and live availability check"
      (is (str/includes? body "name=\"user-handle\""))
      (is (str/includes? body "value=\"SpotlessSource\""))
      (is (str/includes? body ">@<"))
      (is (str/includes? body "data-on:input__debounce.400ms"))
      (is (str/includes? body "/users/me/handle-check")))
    (testing "markdown description"
      (is (str/includes? body "Description"))
      (is (str/includes? body "Markdown")))
    (testing "shared location picker with the ADR 0006 notice"
      (is (str/includes? body "Your location is shown with your name on the Connect map."))
      (is (str/includes? body "name=\"location-name\""))
      (is (str/includes? body "Clear location"))
      (is (str/includes? body "window.GaltLocationMap")))
    (testing "the form saves the Profile through the action URL"
      (is (str/includes? body "action=\"/users/me\"")))
    (testing "actions"
      (is (str/includes? body "Cancel"))
      (is (str/includes? body "Save Profile")))
    (testing "no Groups section and no first-login copy"
      (is (not (str/includes? body "name=\"group")))
      (is (not (str/includes? body "Skip for now")))
      (is (not (str/includes? body "Name (optional)"))))
    (testing "the page loads the shared Leaflet head tags instead of Scittle"
      (let [head-tags (str (get-in response [:body :head-tags]))]
        (is (str/includes? head-tags "leaflet@2.0.0-beta.6"))
        (is (str/includes? head-tags "/assets/js/location-map.js"))
        (is (not (str/includes? head-tags "scittle")))))))

(deftest an-existing-avatar-is-previewed-and-round-tripped
  (let [{:keys [deps user-repo]} (store)
        user-id (add-user! user-repo {:name "Ada" :handle "Ada" :avatar "public/old.png"})
        body (profile-html (get-edit deps user-id))]
    (is (str/includes? body "src=\"public/old.png\""))
    (is (str/includes? body "value=\"public/old.png\""))))

(deftest a-saved-location-is-prefilled-from-double-coordinates
  (let [{:keys [deps user-repo locations]} (store)
        _ (swap! locations assoc 7 {:id 7 :name "Tallinn" :country-code "EE"
                                    :latitude 59.437 :longitude 24.7536})
        user-id (add-user! user-repo {:name "Ada" :handle "Ada" :location-id 7})
        response (get-edit deps user-id)
        body (profile-html response)]
    (is (= 200 (:status response)))
    (is (str/includes? body "59.4370, 24.7536"))
    (is (str/includes? body "value=\"59.437\""))
    (is (str/includes? body "value=\"24.7536\""))))

(deftest the-admin-pill-is-only-shown-to-admins
  (let [{:keys [deps user-repo]} (store)
        admin-id (add-user! user-repo {:name "Ada Admin" :handle "AdaAdmin" :admin true})
        user-id (add-user! user-repo {:name "Ada User" :handle "AdaUser"})]
    (is (str/includes? (profile-html (get-edit deps admin-id)) "Role: Admin"))
    (is (not (str/includes? (profile-html (get-edit deps user-id)) "Role: Admin")))))

(deftest a-legacy-user-without-a-handle-gets-a-derived-unique-handle
  (testing "the derived Handle is pre-filled from the Name"
    (let [{:keys [deps user-repo]} (store)
          user-id (add-user! user-repo {:name "Big-Hearted Bear"})]
      (is (str/includes? (profile-html (get-edit deps user-id))
                         "value=\"BigHeartedBear\""))))
  (testing "a collision with an existing Handle gets a numeric suffix"
    (let [{:keys [deps user-repo]} (store)]
      (add-user! user-repo {:name "Other" :handle "SpotlessSource"})
      (let [user-id (add-user! user-repo {:name "Spotless Source"})]
        (is (str/includes? (profile-html (get-edit deps user-id))
                           "value=\"SpotlessSource2\""))))))

(deftest a-handle-availability-check-excludes-the-current-user
  (let [{:keys [deps user-repo]} (store)
        user-id (add-user! user-repo {:name "Spotless Source" :handle "SpotlessSource"})
        _ (add-user! user-repo {:name "Other" :handle "TakenHandle"})]
    (with-redefs [sse/with-sse capture-sse]
      (testing "the user's own Handle is available to them in any case"
        (let [signals (sent-signals (call-handle-check deps (datastar-handle-request "spotlesssource" user-id)))]
          (is (true? (:handle-available signals)))
          (is (= "" (:handle-error signals)))))
      (testing "another user's Handle is taken in any case"
        (let [signals (sent-signals (call-handle-check deps (datastar-handle-request "TAKENHANDLE" user-id)))]
          (is (false? (:handle-available signals)))
          (is (= "This handle is already taken. Please choose another." (:handle-error signals)))))
      (testing "an invalid Handle fails format validation"
        (let [signals (sent-signals (call-handle-check deps (datastar-handle-request "1bad" user-id)))]
          (is (false? (:handle-available signals)))
          (is (str/includes? (:handle-error signals) "start with a letter")))))))

(deftest saving-the-profile-persists-every-field-and-creates-a-location
  (let [{:keys [deps user-repo locations]}
        (store)
        user-id (add-user! user-repo {:name "Old Name"
                                      :handle "OldHandle"
                                      :description "Old bio"})
        response (put-edit deps user-id
                           {:user-name "  New Name  "
                            :user-handle "  SpotlessSource  "
                            :user-description "  New bio  "
                            :uploaded-url "public/new-avatar.png"
                            :country-code "EE"
                            :city-id "42"
                            :location-name "Tartu"
                            :latitude "58.3776"
                            :longitude "26.7290"})
        saved (ur/find-user-by-id user-repo user-id)
        location (get @locations (:location-id saved))]
    (is (= 303 (:status response)))
    (is (= "/users/me" (get-in response [:headers "Location"])))
    (is (not (contains? response :body)))
    (is (= "New Name" (:name saved)))
    (testing "the Handle keeps the submitted capitalisation"
      (is (= "SpotlessSource" (:handle saved))))
    (is (= "New bio" (:description saved)))
    (is (= "public/new-avatar.png" (:avatar saved)))
    (testing "a valid Location is created once"
      (is (some? (:location-id saved)))
      (is (= "Tartu" (:name location)))
      (is (= 58.3776 (:latitude location)))
      (is (= 1 (count @locations))))))

(deftest removing-an-avatar-persists-null
  (let [{:keys [deps user-repo]} (store)
        user-id (add-user! user-repo {:name "Ada" :handle "Ada" :avatar "public/old.png"})
        response (put-edit deps user-id
                           {:user-name "Ada"
                            :user-handle "Ada"
                            :user-description ""
                            :uploaded-url ""})]
    (is (= 303 (:status response)))
    (is (nil? (:avatar (ur/find-user-by-id user-repo user-id))))))

(deftest clearing-the-location-sets-the-user-location-to-null-without-a-new-row
  (let [{:keys [deps user-repo locations]}
        (store)
        _ (swap! locations assoc 7 {:id 7 :name "Tallinn" :latitude 59.437 :longitude 24.7536})
        user-id (add-user! user-repo {:name "Ada" :handle "Ada" :location-id 7})
        response (put-edit deps user-id
                           {:user-name "Ada"
                            :user-handle "Ada"
                            :user-description ""
                            :uploaded-url ""
                            :country-code ""
                            :city-id ""
                            :location-name ""
                            :latitude ""
                            :longitude ""})]
    (is (= 303 (:status response)))
    (is (nil? (:location-id (ur/find-user-by-id user-repo user-id))))
    (testing "the existing Location row is left untouched and no empty row is created"
      (is (= #{7} (set (keys @locations))))
      (is (= "Tallinn" (get-in @locations [7 :name]))))))

(deftest an-invalid-name-is-a-422-with-the-submitted-values-preserved
  (let [{:keys [deps user-repo]} (store)
        user-id (add-user! user-repo {:name "Old Name"
                                      :handle "SpotlessSource"})
        response (put-edit deps user-id
                           {:user-name "ab"
                            :user-handle "SpotlessSource"
                            :user-description "Still here"
                            :uploaded-url ""
                            :location-name "Tartu"
                            :latitude "58.3776"
                            :longitude "26.7290"})
        body (profile-html response)
        saved (ur/find-user-by-id user-repo user-id)]
    (is (= 422 (:status response)))
    (testing "Stitch error styling and accessible alert"
      (is (str/includes? body "border-status-error"))
      (is (str/includes? body "aria-invalid=\"true\""))
      (is (str/includes? body "role=\"alert\""))
      (is (str/includes? body "Name must be 3 to 42 characters.")))
    (testing "the resubmission form still targets the Profile action"
      (is (str/includes? body "action=\"/users/me\"")))
    (testing "submitted values are preserved"
      (is (str/includes? body "value=\"ab\""))
      (is (str/includes? body "value=\"SpotlessSource\""))
      (is (str/includes? body "Still here"))
      (is (str/includes? body "Tartu")))
    (testing "nothing was saved"
      (is (= "Old Name" (:name saved)))
      (is (= "SpotlessSource" (:handle saved))))))

(deftest an-invalid-handle-is-a-422-with-the-submitted-values-preserved
  (let [{:keys [deps user-repo]} (store)
        user-id (add-user! user-repo {:name "Ada" :handle "OldHandle"})
        response (put-edit deps user-id
                           {:user-name "Ada"
                            :user-handle "bad handle"
                            :user-description "Still here"
                            :uploaded-url ""})
        body (profile-html response)
        saved (ur/find-user-by-id user-repo user-id)]
    (is (= 422 (:status response)))
    (is (str/includes? body "border-status-error"))
    (is (str/includes? body "aria-invalid=\"true\""))
    (is (str/includes? body "role=\"alert\""))
    (is (str/includes? body "start with a letter"))
    (is (str/includes? body "value=\"bad handle\""))
    (is (str/includes? body "value=\"Ada\""))
    (is (= "OldHandle" (:handle saved)))))

(deftest a-handle-taken-by-another-user-is-a-422-in-any-case
  (let [{:keys [deps user-repo]} (store)
        _ (add-user! user-repo {:name "Other" :handle "SpotlessSource"})
        user-id (add-user! user-repo {:name "Ada" :handle "Ada"})
        response (put-edit deps user-id
                           {:user-name "Ada"
                            :user-handle "SPOTLESSSOURCE"
                            :user-description ""
                            :uploaded-url ""})
        body (profile-html response)]
    (is (= 422 (:status response)))
    (is (str/includes? body "This handle is already taken. Please choose another."))
    (is (str/includes? body "value=\"SPOTLESSSOURCE\""))
    (is (= "Ada" (:handle (ur/find-user-by-id user-repo user-id))))))

(deftest the-editor-uses-the-session-user-and-never-touches-groups
  (let [{:keys [deps user-repo]} (store)
        user-id (add-user! user-repo {:name "Ada" :handle "Ada"})
        response (put-edit deps user-id
                           {:user-name "Ada"
                            :user-handle "Ada"
                            :user-description "No groups here"
                            :uploaded-url ""
                            :group-name "Sneaky Group"
                            :group-id "1"})
        body (profile-html (get-edit deps user-id))]
    (is (= 303 (:status response)))
    (is (not (str/includes? body "Sneaky Group")))
    (is (not (str/includes? body "name=\"group-name\"")))
    (is (str/includes? body "No groups here"))))

(deftest an-unknown-session-user-is-a-404
  (let [{:keys [deps]} (store)
        unknown-id (random-uuid)]
    (is (= 404 (:status (get-edit deps unknown-id))))
    (is (= 404 (:status (put-edit deps unknown-id
                                  {:user-name "Ada"
                                   :user-handle "Ada"
                                   :uploaded-url ""}))))))

;; Profile Completion keeps its own lightweight form.

(defn- completion-deps
  [user-repo]
  (assoc (full-deps user-repo (location-repo (atom {})))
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
    (testing "the completion page keeps its copy"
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

(deftest saving-the-profile-completion-uses-a-query-param-return-to
  (let [stores (support/stores)
        user-id (support/seed-user stores false)
        user-repo (:users stores)
        _ (ur/update-user user-repo user-id {:name "Generated Name"})]
    (testing "a direct PUT can carry the destination in the query string"
      (let [response (users/update-profile-completion
                      (completion-deps user-repo)
                      {:session {:user-id user-id}
                       :params {:user-name "Sovereign Reader"}
                       :query-params {"return_to" "/learn/bitcoin"}})]
        (is (= 303 (:status response)))
        (is (= "/learn/bitcoin" (get-in response [:headers "Location"])))))
    (testing "the query destination is still checked for off-site redirects"
      (let [response (users/update-profile-completion
                      (completion-deps user-repo)
                      {:session {:user-id user-id}
                       :params {:user-name "Sovereign Reader"}
                       :query-params {"return_to" "https://evil.example"}})]
        (is (= 303 (:status response)))
        (is (= "/" (get-in response [:headers "Location"])))))))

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
