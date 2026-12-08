(ns galt.core.infrastructure.web.middleware-test
  (:require
   [clojure.test :refer [deftest is]]
   [reitit.ring]
   [reitit.core]
   [galt.core.infrastructure.web.middleware :as middleware]
   [clojure.string :as str]))

(deftest wrap-auth-test
  (let [always-ok-handler (constantly {:status 200})
        routes [["/login" {:name :login :get always-ok-handler}]
                ["/groups" {:name :groups
                            :min-role :user
                            :get {:handler always-ok-handler :min-role :user}
                            :post {:handler always-ok-handler :min-role :user}}]
                ["/groups/new" {:name :groups/new :post always-ok-handler :min-role :user}]
                ["/explode" {:name :explode :delete always-ok-handler :min-role :admin}]]
        router (reitit.ring/router routes)
        admins #{2}
        find-user-by-id (fn [user-id] {:id user-id :admin (contains? admins user-id)})
        handler (-> (reitit.ring/ring-handler router nil)
                    (middleware/wrap-auth ,,, router {:find-user-by-id find-user-by-id}))
        ->req (fn [method uri session]
                {:request-method method :uri uri :session session})]
    (is (= 200 (:status (handler (->req :get "/login" {})))))
    (is (= 302 (:status (handler (->req :get "/groups" {})))))
    (is (= "/login?return_to=%2Fgroups%3Fx%3D1"
           (get-in (handler {:request-method :get :uri "/groups" :query-string "x=1" :session {}})
                   [:headers "Location"]))
        "anonymous visitors are sent to log in and come back to the page they wanted")
    (is (= 200 (:status (handler (->req :get "/groups" {:user-id 1})))))
    (is (= 302 (:status (handler (->req :post "/groups" {})))))
    (is (= 200 (:status (handler (->req :post "/groups" {:user-id 1})))))
    (is (= 302 (:status (handler (->req :post "/groups/new" {})))))
    (is (= 200 (:status (handler (->req :post "/groups/new" {:user-id 1})))))
    (is (= 302 (:status (handler (->req :delete "/explode" {:user-id 1})))))
    (is (= 200 (:status (handler (->req :delete "/explode" {:user-id 2})))))
    (is (= 302 (:status (handler (->req :delete "/explode" {:user-id 3 :admin true}))))
        "a session flag alone no longer makes an admin")))

(deftest sliding-session-cookie-test
  (let [response ((middleware/wrap-sliding-session-cookie (constantly {:status 200}))
                  {:session/key "k" :uri "/"})
        rotated ((middleware/wrap-sliding-session-cookie
                  (constantly {:status 200 :session {:user-id 1}}))
                 {:session/key "k" :uri "/"})]
    (is (= {} (:session-cookie-attrs response)))
    (is (not (contains? rotated :session-cookie-attrs)))))

(deftest wrap-with-logger-rethrows-original-exception
  (let [boom (ex-info "upload exploded" {:op :put-object})
        handler (middleware/wrap-with-logger (fn [_] (throw boom)))
        caught (try
                 (handler {:uri "/files" :request-method :post :remote-addr "127.0.0.1"})
                 nil
                 (catch Throwable t t))]
    (is (identical? boom caught)
        "the original handler exception must propagate, not a ClassCastException from log-data")))
