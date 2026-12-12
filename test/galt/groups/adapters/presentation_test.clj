(ns galt.groups.adapters.presentation-test
  (:require
   [clojure.test :refer [deftest is testing]]
   [galt.groups.adapters.presentation :as presentation]))

(deftest the-default-group-avatar-is-a-static-public-asset
  (is (= "/assets/images/avatar-128x128.png" presentation/default-group-avatar)))

(deftest a-group-without-an-avatar-gets-the-default
  (doseq [avatar [nil "" "   "]]
    (is (= presentation/default-group-avatar
           (presentation/group-avatar-url (fn [key] (str "/files/" key)) avatar))
        (pr-str avatar))))

(deftest a-group-avatar-key-is-resolved-through-the-asset-url-helper
  (testing "a stored key resolves to its asset URL"
    (is (= "/files/groups/avatar.png"
           (presentation/group-avatar-url (fn [key] (str "/files/" key))
                                          "groups/avatar.png"))))
  (testing "without an asset URL helper the key passes through"
    (is (= "groups/avatar.png"
           (presentation/group-avatar-url nil "groups/avatar.png"))))
  (testing "an unresolvable key falls back to the default"
    (is (= presentation/default-group-avatar
           (presentation/group-avatar-url (fn [_] nil) "groups/avatar.png")))))
