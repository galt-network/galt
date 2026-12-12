(ns galt.groups.adapters.presentation-test
  (:require
   [clojure.java.io :as io]
   [clojure.test :refer [deftest is testing]]
   [galt.groups.adapters.presentation :as presentation]
   [galt.groups.adapters.presentation.group-view :as group-view])
  (:import
   (javax.imageio ImageIO)))

(deftest a-group-location-label-joins-the-name-and-country
  (is (= "Austin • United States"
         (group-view/location-label {:name "Austin"} "United States")))
  (testing "either part is enough on its own"
    (is (= "Austin" (group-view/location-label {:name "Austin"} nil)))
    (is (= "United States" (group-view/location-label {} "United States"))))
  (testing "without a Location there is no label"
    (is (nil? (group-view/location-label nil nil)))))

(deftest the-default-group-avatar-is-a-group-specific-static-asset
  (is (= "/assets/images/default-group-avatar.png"
         presentation/default-group-avatar)))

(deftest the-default-group-avatar-decodes-as-a-square-image
  (let [resource (io/resource "public/images/default-group-avatar.png")]
    (is (some? resource)
        "resources/public/images/default-group-avatar.png is on the classpath")
    (when resource
      (with-open [input (io/input-stream resource)]
        (let [image (ImageIO/read input)]
          (is (some? image) "the asset decodes as an image")
          (when image
            (is (= (.getWidth image) (.getHeight image))
                "the default Group avatar is square")))))))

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
