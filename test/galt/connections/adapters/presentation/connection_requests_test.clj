(ns galt.connections.adapters.presentation.connection-requests-test
  (:require
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]
   [galt.connections.adapters.presentation.connection-requests :as presentation]
   [hiccup2.core :as h]))

(def alice #uuid "01900000-0000-7000-8000-000000000101")
(def bob #uuid "01900000-0000-7000-8000-000000000102")

(defn- html
  [hiccup]
  (str (h/html hiccup)))

(defn- model
  [overrides]
  (merge {:visible? true
          :total 5
          :shown 1
          :next-offset 3
          :exhausted? false
          :empty? false
          :summary "Showing 1 of 5 — scroll for more"
          :requests-url "/users/me/connection-requests"
          :accept-all-url "/users/me/connection-requests/accept-all"
          :deny-all-url "/users/me/connection-requests/deny-all"
          :requests [{:id bob
                      :requester-id bob
                      :name "Bob Brown"
                      :handle-label "@bob"
                      :href "/users/01900000-0000-7000-8000-000000000102"
                      :avatar-url "/assets/images/default-user-avatar.png"
                      :time-label "• 2d ago"
                      :accept-url "/users/me/connection-requests/01900000-0000-7000-8000-000000000102/accept"
                      :decline-url "/users/me/connection-requests/01900000-0000-7000-8000-000000000102/decline"}]}
         overrides))

(deftest the-queue-renders-its-heading-count-bulk-actions-and-rows
  (let [markup (html (presentation/section (model nil)))]
    (is (str/includes? markup "id=\"connection-requests-section\""))
    (is (str/includes? markup ">Connection requests<"))
    (is (re-find #"connection-requests-count[^>]*>5<" markup))
    (is (str/includes? markup "Deny all"))
    (is (str/includes? markup "Accept all"))
    (is (str/includes? markup "done_all"))
    (testing "the requester row"
      (is (str/includes? markup "id=\"connection-request-01900000-0000-7000-8000-000000000102\""))
      (is (str/includes? markup "href=\"/users/01900000-0000-7000-8000-000000000102\""))
      (is (str/includes? markup "Bob Brown"))
      (is (str/includes? markup "@bob"))
      (is (str/includes? markup "• 2d ago"))
      (is (str/includes? markup "/assets/images/default-user-avatar.png"))
      (is (str/includes? markup "Decline"))
      (is (str/includes? markup ">check<"))
      (is (str/includes? markup "Accept"))
      (is (str/includes? markup "data-on:click=\"@post(&apos;/users/me/connection-requests/01900000-0000-7000-8000-000000000102/accept&apos;)\""))
      (is (str/includes? markup "data-on:click=\"@post(&apos;/users/me/connection-requests/01900000-0000-7000-8000-000000000102/decline&apos;)\"")))
    (testing "requests without a note omit the note paragraph"
      (is (not (str/includes? markup "text-pretty"))))))

(deftest requests-with-a-personal-note-render-and-escape-it
  (let [markup (html (presentation/section
                      (model {:requests [(assoc (first (:requests (model nil)))
                                                :note "Hello <script>alert(1)</script> let's connect!")]})))]
    (is (str/includes? markup "text-pretty"))
    (is (str/includes? markup "Hello &lt;script&gt;alert(1)&lt;/script&gt; let"))
    (is (not (str/includes? markup "<script>alert(1)</script>")))))

(deftest the-queue-is-hidden-when-empty-on-initial-load
  (is (nil? (presentation/section (model {:visible? false :total 0 :requests []})))))

(deftest an-in-place-empty-queue-keeps-the-card-and-hides-bulk-actions
  (let [markup (html (presentation/section
                      (model {:total 0
                              :shown 0
                              :next-offset 0
                              :exhausted? true
                              :empty? true
                              :requests []
                              :summary "Showing all 0"})))]
    (is (str/includes? markup ">Connection requests<"))
    (is (re-find #"connection-requests-count[^>]*>0<" markup))
    (is (str/includes? markup "No pending connection requests."))
    (is (re-find #"<div class=\"hidden\" id=\"connection-requests-bulk-actions\"" markup))
    (is (not (str/includes? (subs markup (str/index-of markup "connection-requests-list"))
                            "connection-request-01900000")))))

(deftest the-queue-signals-paging-and-has-an-append-sentinel
  (let [markup (html (presentation/section (model nil)))]
    (is (str/includes? markup "data-signals"))
    (is (str/includes? markup "connectionRequestsOffset"))
    (is (str/includes? markup "connectionRequestsExhausted"))
    (is (str/includes? markup "data-on-intersect"))
    (is (str/includes? markup "?patch-mode=append"))
    (is (str/includes? markup "Showing 1 of 5 — scroll for more")))
  (testing "an exhausted queue does not ask for more"
    (let [markup (html (presentation/section
                        (model {:next-offset 5 :exhausted? true
                                :summary "Showing all 5"})))]
      (is (str/includes? markup "Showing all 5"))
      (is (not (str/includes? (subs markup (str/index-of markup "connection-requests-sentinel"))
                              "?patch-mode=append"))))))

(deftest requester-text-is-escaped
  (let [markup (html (presentation/section
                      (model {:requests [(assoc (first (:requests (model nil)))
                                                :name "<script>alert(1)</script>"
                                                :handle-label "@<b>handle</b>")]})))]
    (is (not (str/includes? markup "<script>alert(1)</script>")))
    (is (str/includes? markup "&lt;script&gt;alert(1)&lt;/script&gt;"))
    (is (str/includes? markup "&lt;b&gt;handle&lt;/b&gt;"))))
