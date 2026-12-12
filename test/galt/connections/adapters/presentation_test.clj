(ns galt.connections.adapters.presentation-test
  (:require
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]
   [galt.connections.adapters.presentation :as presentation]
   [hiccup2.core :as h]))

(def alice #uuid "01900000-0000-7000-8000-000000000101")
(def bob #uuid "01900000-0000-7000-8000-000000000102")

(defn- html
  [hiccup]
  (str (h/html hiccup)))

(defn- people-model
  [overrides]
  (merge {:owner-id alice
          :viewer-id nil
          :total 8
          :shown 1
          :next-offset 6
          :summary "Showing 1 of 8 — scroll for more"
          :empty? false
          :exhausted? false
          :query ""
          :common-only? false
          :show-common? false
          :people-url "/users/01900000-0000-7000-8000-000000000101/connections/people"
          :people [{:id bob
                    :name "Bob Brown"
                    :handle "bob"
                    :handle-label "@bob"
                    :href "/users/01900000-0000-7000-8000-000000000102"
                    :avatar-url "/assets/images/default-user-avatar.png"
                    :mutual? false}]}
         overrides))

(deftest the-banner-action-renders-only-the-actions-that-are-possible
  (testing "no relationship yet"
    (let [markup (html (presentation/connection-action
                        {:state :none
                         :connect-url "/users/01900000-0000-7000-8000-000000000102/connect"}))]
      (is (str/includes? markup "profile-connection-action"))
      (is (str/includes? markup "Connect"))
      (is (str/includes? markup "$connectModalOpen = true"))
      (is (not (str/includes? markup "@post(")))
      (is (not (str/includes? markup "Pending")))))
  (testing "the viewer already asked"
    (let [markup (html (presentation/connection-action {:state :pending-outgoing}))]
      (is (str/includes? markup "Pending"))
      (is (str/includes? markup "disabled"))
      (is (not (str/includes? markup "data-on:click")))))
  (testing "the owner asked the viewer"
    (let [markup (html (presentation/connection-action
                        {:state :pending-incoming
                         :accept-url "/users/01900000-0000-7000-8000-000000000102/connection/accept"}))]
      (is (str/includes? markup "Accept connection"))
      (is (str/includes? markup "/users/01900000-0000-7000-8000-000000000102/connection/accept"))
      (is (str/includes? markup "@post("))))
  (testing "an accepted Connection is read only"
    (let [markup (html (presentation/connection-action {:state :connected}))]
      (is (str/includes? markup "Connected"))
      (is (not (str/includes? markup "data-on:click")))))
  (testing "own Profile and anonymous visitors have no action"
    (is (nil? (presentation/connection-action {:state :self})))
    (is (nil? (presentation/connection-action {:state :anonymous}))))
  (testing "an unknown state renders nothing"
    (is (nil? (presentation/connection-action {:state :surprise})))))

(deftest the-connect-modal-renders-only-when-a-request-can-be-sent
  (is (nil? (presentation/connect-modal {:banner {:state :anonymous}
                                         :user {:name "Marcus Vance"}})))
  (is (nil? (presentation/connect-modal {:banner {:state :pending-outgoing}
                                         :user {:name "Marcus Vance"}})))
  (let [markup (html (presentation/connect-modal
                      {:banner {:state :none
                                :connect-url "/users/01900000-0000-7000-8000-000000000102/connect"}
                       :user {:name "Marcus Vance"
                              :handle-label "@marcusv"
                              :avatar-url "/assets/images/default-user-avatar.png"}
                       :location-label "Zurich, Switzerland"}))]
    (is (str/includes? markup "<dialog"))
    (is (str/includes? markup "id=\"connect-modal\""))
    (is (str/includes? markup "Connect with Marcus Vance"))
    (is (str/includes? markup "@marcusv • Zurich, Switzerland"))
    (is (str/includes? markup "Personal note"))
    (is (str/includes? markup "Hello. I would like to connect with you"))
    (is (str/includes? markup "maxlength=\"256\""))
    (is (str/includes? markup "Send Request"))
    (is (str/includes? markup "Cancel"))
    (is (str/includes? markup "/users/01900000-0000-7000-8000-000000000102/connect"))
    (is (str/includes? markup "@post("))))

(deftest the-people-tab-shows-the-count
  (let [markup (html (presentation/people-tab (people-model nil)))]
    (is (str/includes? markup "role=\"tab\""))
    (is (str/includes? markup "connections-people-tab"))
    (is (str/includes? markup "People ("))
    (is (str/includes? markup "connections-people-count"))
    (is (str/includes? markup ">8<"))))

(deftest the-people-search-debounces-and-resets-the-page
  (let [markup (html (presentation/people-search (people-model nil)))]
    (is (str/includes? markup "Filter by name or @handle..."))
    (is (str/includes? markup "data-bind=\"connectionsQuery\""))
    (is (str/includes? markup "data-on:input__debounce.300ms"))
    (is (str/includes? markup "$connectionsOffset = 0"))
    (is (str/includes? markup "/connections/people?patch-mode=inner"))))

(deftest people-cards-link-to-the-profile-and-fall-back-to-the-default-avatar
  (let [markup (html (presentation/person-card (first (:people (people-model nil)))))]
    (is (str/includes? markup "href=\"/users/01900000-0000-7000-8000-000000000102\""))
    (is (str/includes? markup "Bob Brown"))
    (is (str/includes? markup "@bob"))
    (is (str/includes? markup "/assets/images/default-user-avatar.png"))
    (is (not (str/includes? markup "handshake")))))

(deftest mutual-people-show-the-handshake
  (let [markup (html (presentation/person-card
                      (assoc (first (:people (people-model nil))) :mutual? true)))]
    (is (str/includes? markup "handshake"))
    (is (str/includes? markup "title=\"Common connection\""))))

(deftest user-entered-people-text-is-escaped
  (let [markup (html (presentation/person-card
                      {:id bob
                       :name "<script>alert(1)</script>"
                       :handle "<b>handle</b>"
                       :handle-label "@<b>handle</b>"
                       :href "/users/x"
                       :avatar-url "/assets/images/default-user-avatar.png"
                       :mutual? false}))]
    (is (not (str/includes? markup "<script>alert(1)</script>")))
    (is (str/includes? markup "&lt;script&gt;alert(1)&lt;/script&gt;"))
    (is (str/includes? markup "&lt;b&gt;handle&lt;/b&gt;"))))

(deftest the-people-results-render-the-summary-empty-state-and-sentinel
  (let [markup (html (presentation/people-results (people-model nil)))]
    (is (str/includes? markup "connections-people-grid"))
    (is (str/includes? markup "Showing 1 of 8 — scroll for more"))
    (is (str/includes? markup "connections-people-sentinel"))
    (is (str/includes? markup "data-on-intersect"))
    (is (str/includes? markup "?patch-mode=append")))
  (let [markup (html (presentation/people-results
                      (people-model {:empty? true :total 0 :shown 0
                                     :summary "0 connections" :exhausted? true})))]
    (is (str/includes? markup "No matching connections found."))
    (is (str/includes? markup "0 connections"))))

(deftest the-common-connections-switch-follows-the-viewer
  (let [hidden (html (presentation/common-connections-switch (people-model nil)))]
    (is (not (str/includes? hidden "Common connections"))))
  (let [markup (html (presentation/common-connections-switch
                      (people-model {:show-common? true :viewer-id bob})))]
    (is (str/includes? markup "role=\"switch\""))
    (is (str/includes? markup "aria-checked=\"false\""))
    (is (str/includes? markup "Common connections"))
    (is (str/includes? markup "$connectionsCommonOnly = !$connectionsCommonOnly"))
    (is (str/includes? markup "?patch-mode=inner")))
  (let [checked (html (presentation/common-connections-switch
                       (people-model {:show-common? true :viewer-id bob
                                      :common-only? true})))]
    (is (str/includes? checked "aria-checked=\"true\""))))

(deftest the-composed-people-section-contains-the-search-results-and-switch
  (let [markup (html (presentation/people-section
                      (people-model {:show-common? true :viewer-id bob})))]
    (is (str/includes? markup "Filter by name or @handle..."))
    (is (str/includes? markup "connections-people-results"))
    (is (str/includes? markup "Common connections"))))
