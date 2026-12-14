(ns galt.users.domain.use-cases.complete-profile-test
  (:require
   [clojure.test :refer [deftest is testing]]
   [galt.users.domain.use-cases.complete-profile :as complete-profile]))

(defn- use-case
  [updated input]
  (complete-profile/complete-profile-use-case
   {:update-user (fn [user-id attributes]
                   (reset! updated {:user-id user-id :attributes attributes})
                   (merge {:id user-id} attributes))}
   input))

(deftest a-complete-profile-saves-only-the-completion-fields
  (let [updated (atom nil)
        user-id (random-uuid)
        [status user errors] (use-case updated
                                       {:user-id user-id
                                        :name "  Spotless Source  "
                                        :avatar "public/avatar.png"
                                        :description "  Sound money reader.  "})]
    (is (= :ok status))
    (is (nil? errors))
    (is (= user-id (:id user)))
    (is (= {:user-id user-id
            :attributes {:name "Spotless Source"
                         :avatar "public/avatar.png"
                         :description "Sound money reader."}}
           @updated))))

(deftest a-completion-without-an-avatar-keeps-the-saved-one
  (let [updated (atom nil)
        [status] (use-case updated
                           {:user-id (random-uuid)
                            :name "Sovereign Reader"
                            :avatar nil
                            :description nil})]
    (is (= :ok status))
    (is (= {:name "Sovereign Reader"}
           (:attributes @updated)))))

(deftest an-invalid-name-is-refused-before-any-update
  (doseq [name ["" "ab" "  ab  " (apply str (repeat 43 "a"))]]
    (testing (pr-str name)
      (let [updated (atom nil)
            [status result errors] (use-case updated
                                             {:user-id (random-uuid)
                                              :name name
                                              :avatar "public/avatar.png"
                                              :description "Bio"})]
        (is (= :error status))
        (is (nil? result))
        (is (= :users/err-name-length (first (:name errors))))
        (is (nil? @updated))))))

(deftest a-failed-update-is-an-error
  (let [updated (atom nil)
        use-case (partial complete-profile/complete-profile-use-case
                          {:update-user (fn [_ _]
                                          (reset! updated true)
                                          nil)})
        [status result errors] (use-case {:user-id (random-uuid)
                                          :name "Sovereign Reader"})]
    (is (= :error status))
    (is (nil? result))
    (is (seq errors))
    (is (true? @updated))))
