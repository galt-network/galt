(ns galt.core.infrastructure.web.routes-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [galt.core.infrastructure.web.helpers :as web-helpers]
            [galt.core.infrastructure.web.routes :as sut]
            [galt.members.domain.member-repository :as mr]
            [galt.members.domain.user-repository :as ur]
            [ring.middleware.session.memory :as memory]
            [ring.mock.request :as mock]))

(def ^:private deps
  {:user-repo (reify ur/UserRepository
                (find-user-by-id [_ _] nil))
   :member-repo (reify mr/MemberRepository
                  (find-member-by-user-id [_ _] nil))
   :asset-url identity
   :render web-helpers/render-html
   :with-layout (fn [_deps h] h)
   :with-new-layout web-helpers/with-new-layout})

(defn- page
  [path session]
  (let [handler (sut/handler (memory/memory-store) (sut/router deps) {})]
    (handler (cond-> (mock/request :get path)
               session (assoc :session session)))))

(deftest upload-is-for-signed-in-users
  (let [handler (sut/handler (memory/memory-store)
                             (sut/router deps)
                             {:max-upload-bytes 1048576})
        response (handler (mock/request :post "/files"))]
    (is (= 302 (:status response)))
    (is (str/starts-with? (get-in response [:headers "Location"]) "/members/login"))))

(deftest about-page-is-public-and-in-the-new-layout
  (let [{:keys [status body]} (page "/about" nil)]
    (is (= 200 status))
    (is (str/starts-with? body "<html class=\"dark\" lang=\"en\">"))
    (is (str/includes? body "aria-label=\"Mobile Navigation\""))
    (is (str/includes? body "href=\"/about\""))
    (is (str/includes? body "Who is behind it"))
    (is (str/includes? body "Get in touch"))))

(deftest about-page-marks-about-active
  (let [active (re-seq #"(?s)<a [^>]*aria-current=\"page\"[^>]*>" (:body (page "/about" nil)))]
    (is (= 2 (count active)))
    (is (every? #(str/includes? % "href=\"/about\"") active))))
