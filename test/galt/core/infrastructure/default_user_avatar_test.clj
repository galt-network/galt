(ns galt.core.infrastructure.default-user-avatar-test
  (:require
   [clojure.java.io :as io]
   [clojure.test :refer [deftest is]])
  (:import
   (javax.imageio ImageIO)))

(deftest default-user-avatar-asset-exists-on-the-classpath
  (let [resource (io/resource "public/images/default-user-avatar.png")]
    (is (some? resource) "resources/public/images/default-user-avatar.png is on the classpath")
    (when resource
      (with-open [input (io/input-stream resource)]
        (let [image (ImageIO/read input)]
          (is (some? image) "the asset decodes as an image")
          (when image
            (is (= (.getWidth image) (.getHeight image))
                "the default User avatar is square")))))))
