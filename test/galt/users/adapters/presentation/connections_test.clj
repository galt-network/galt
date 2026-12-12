(ns galt.users.adapters.presentation.connections-test
  (:require
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]
   [galt.users.adapters.presentation.connections :as connections]
   [hiccup2.core :as h]))

(def alice #uuid "01900000-0000-7000-8000-000000000101")
(def bob #uuid "01900000-0000-7000-8000-000000000102")
(def group-id #uuid "01900000-0000-7000-8000-000000000201")

(def directory-url (str "/users/" alice "/connections"))

(defn- html
  [hiccup]
  (str (h/html hiccup)))

(defn- group-card
  [overrides]
  (merge {:id group-id
          :name "Austin Bitcoin"
          :href (str "/groups/" group-id)
          :avatar-url "/assets/images/avatar-128x128.png"
          :member-label "148 members"
          :role-label "Founder"
          :role-classes ["bg-primary-container" "border-border-gold"
                         "text-on-primary-container"]
          :mutual? false}
         overrides))

(defn- people-model
  [overrides]
  (merge {:owner-id alice
          :viewer-id nil
          :total 1
          :shown 1
          :next-offset 1
          :summary "Showing all 1"
          :empty? false
          :exhausted? true
          :query ""
          :common-only? false
          :show-common? false
          :people-url directory-url
          :tab-label "People (1)"
          :people [{:id bob
                    :name "Bob Brown"
                    :handle "bob"
                    :handle-label "@bob"
                    :href (str "/users/" bob)
                    :avatar-url "/assets/images/default-user-avatar.png"
                    :mutual? false}]}
         overrides))

(defn- groups-model
  [overrides]
  (merge {:owner-id alice
          :viewer-id nil
          :total 1
          :shown 1
          :next-offset 1
          :summary "Showing all 1"
          :empty? false
          :exhausted? true
          :query ""
          :common-only? false
          :show-common? false
          :groups-url directory-url
          :tab-label "Groups (1)"
          :groups [(group-card nil)]}
         overrides))

(defn- model
  [overrides]
  (merge {:active-tab :people
          :show-common? false
          :common-only? false
          :create-group-url nil
          :directory-url directory-url
          :people (people-model nil)
          :groups (groups-model nil)}
         overrides))

(deftest a-group-card-shows-member-count-role-and-mutual-marker
  (let [markup (html (connections/group-card (group-card nil)))]
    (is (str/includes? markup (str "href=\"/groups/" group-id "\"")))
    (is (str/includes? markup "Austin Bitcoin"))
    (is (str/includes? markup "148 members"))
    (is (str/includes? markup ">Founder<"))
    (is (str/includes? markup "rounded-lg"))
    (is (not (str/includes? markup "Mutual"))))
  (let [markup (html (connections/group-card (group-card {:mutual? true})))]
    (is (str/includes? markup "148 members • Mutual")))
  (let [markup (html (connections/group-card
                      (group-card {:name "Only One"
                                   :member-label "1 member"
                                   :role-label "Member"
                                   :role-classes ["bg-surface-container-lowest"]})))]
    (is (str/includes? markup "1 member"))
    (is (str/includes? markup ">Member<"))))

(deftest user-entered-group-text-is-escaped
  (let [markup (html (connections/group-card
                      (group-card {:name "<script>alert(1)</script>"
                                   :member-label "<b>1 member</b>"
                                   :role-label "<i>Founder</i>"})))]
    (is (not (str/includes? markup "<script>alert(1)</script>")))
    (is (str/includes? markup "&lt;script&gt;alert(1)&lt;/script&gt;"))
    (is (str/includes? markup "&lt;b&gt;1 member&lt;/b&gt;"))
    (is (str/includes? markup "&lt;i&gt;Founder&lt;/i&gt;"))))

(deftest groups-results-render-a-grid-empty-state-and-sentinel
  (let [markup (html (connections/groups-results (groups-model nil)))]
    (is (str/includes? markup "connections-groups-grid"))
    (is (str/includes? markup "connections-groups-summary"))
    (is (str/includes? markup "data-on-intersect"))
    (is (str/includes? markup "connectionsGroupsOffset &gt; 0"))
    (is (str/includes? markup (str directory-url "?patch-mode=append"))))
  (let [markup (html (connections/groups-results
                      (groups-model {:groups []
                                     :empty? true
                                     :total 0
                                     :summary "0 connections"})))]
    (is (str/includes? markup "No matching connections found."))))

(deftest the-tablist-carries-both-counts-and-the-active-tab
  (let [markup (html (connections/tablist (model nil)))]
    (is (str/includes? markup "role=\"tablist\""))
    (is (str/includes? markup "connections-people-tab"))
    (is (str/includes? markup "connections-groups-tab"))
    (is (str/includes? markup "connections-people-count"))
    (is (str/includes? markup "connections-groups-count"))
    (is (str/includes? markup "People ("))
    (is (str/includes? markup "Groups ("))
    (is (str/includes? markup "aria-selected=\"true\""))
    (is (str/includes? markup "$connectionsTab = &apos;groups&apos;"))
    (is (str/includes? markup (str directory-url "?patch-mode=inner")))))

(deftest the-directory-mounts-the-people-components-and-shared-search
  (let [markup (html (connections/directory (model nil)))]
    (is (str/includes? markup "connections-people-tab"))
    (is (str/includes? markup "connections-people-count"))
    (is (str/includes? markup "connections-people-search"))
    (is (str/includes? markup "Filter by name or @handle..."))
    (is (str/includes? markup "data-on:input__debounce.300ms"))
    (is (str/includes? markup "connections-people-results"))
    (is (str/includes? markup "connections-panel"))
    (is (not (str/includes? markup "connections-groups-results")))))

(deftest the-directory-switches-the-panel-to-groups
  (let [markup (html (connections/directory (model {:active-tab :groups})))]
    (is (str/includes? markup "connections-groups-results"))
    (is (not (str/includes? markup "connections-people-results")))
    (is (str/includes? markup "Austin Bitcoin"))))

(deftest the-connections-section-keeps-owner-and-viewer-controls-apart
  (testing "own profile gets Create Group but no Common switch"
    (let [markup (html (connections/section
                        (model {:create-group-url "/groups/new"})))]
      (is (str/includes? markup "Connections"))
      (is (str/includes? markup "connectionsTab"))
      (is (str/includes? markup "Create Group"))
      (is (str/includes? markup "href=\"/groups/new\""))
      (is (not (str/includes? markup "Common connections")))))
  (testing "another profile gets the Common switch but no Create Group"
    (let [markup (html (connections/section
                        (model {:show-common? true
                                :people (people-model {:show-common? true
                                                       :viewer-id bob})})))]
      (is (str/includes? markup "Common connections"))
      (is (str/includes? markup "role=\"switch\""))
      (is (str/includes? markup "aria-checked=\"false\""))
      (is (str/includes? markup (str directory-url "?patch-mode=inner")))
      (is (not (str/includes? markup "Create Group"))))))

(deftest the-common-switch-refreshes-the-whole-directory
  (let [markup (html (connections/section
                      (model {:show-common? true
                              :people (people-model {:show-common? true
                                                     :viewer-id bob})})))]
    (is (str/includes? markup "$connectionsCommonOnly = !$connectionsCommonOnly"))
    (is (str/includes? markup directory-url))))
