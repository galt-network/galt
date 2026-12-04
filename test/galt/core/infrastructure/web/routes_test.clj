(ns galt.core.infrastructure.web.routes-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [galt.core.infrastructure.web.routes :as sut]
            [ring.middleware.session.memory :as memory]
            [ring.mock.request :as mock]))

(deftest upload-is-for-signed-in-users
  (let [handler (sut/handler (memory/memory-store)
                             (sut/router {:with-layout (fn [_deps h] h)})
                             {:max-upload-bytes 1048576})
        response (handler (mock/request :post "/files"))]
    (is (= 302 (:status response)))
    (is (str/starts-with? (get-in response [:headers "Location"]) "/members/login"))))
