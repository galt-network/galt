(ns galt.users.adapters.presentation.connections
  (:require
   [galt.connections.adapters.presentation :as people-presentation]
   [galt.core.views.datastar-helpers :refer [js-literal]]
   [galt.core.views.new-layout :as layout]
   [galt.shared.translation :as translation]))

(def ^:private card-classes
  ["flex" "items-center" "justify-between" "gap-2.5" "p-3" "rounded-lg"
   "bg-surface-container" "border" "border-border-subtle"
   "hover:border-primary/50" "transition-colors" "group" "min-w-0"])

(def ^:private group-avatar-classes
  ["w-10" "h-10" "rounded-lg" "object-cover" "border" "border-border-gold"
   "shrink-0"])

(def ^:private role-base-classes
  ["px-2" "py-0.5" "rounded-full" "border" "font-label" "text-label-xs"
   "uppercase" "shrink-0"])

(def ^:private grid-classes
  ["grid" "grid-cols-1" "sm:grid-cols-2" "lg:grid-cols-3" "gap-3"])

(def ^:private tab-track-classes
  ["inline-flex" "p-1" "rounded-lg" "bg-surface-container-lowest"
   "border" "border-border-subtle" "self-start" "shrink-0"])

(def ^:private tab-classes
  ["px-4" "py-1.5" "rounded-md" "font-label" "text-label-xs" "uppercase"
   "tracking-wider" "transition-colors" "whitespace-nowrap"])

(defn- tab-classes-for
  [active?]
  (if active?
    (conj tab-classes "bg-primary" "text-on-primary")
    (conj tab-classes "text-text-muted" "hover:text-text-primary")))

(defn group-card
  "One Group membership card. `:member-label`, `:role-label`, `:role-classes`,
  `:href`, `:avatar-url` and `:mutual?` come from groups-tab-view-model."
  [{:keys [name member-label role-label role-classes href avatar-url mutual? translator locale]}]
  (let [t (translation/translator-fn translator locale)]
    [:a {:href href :class card-classes}
     [:div {:class ["flex" "items-center" "gap-3" "min-w-0"]}
      [:img {:src avatar-url :alt "" :class group-avatar-classes}]
      [:div {:class ["min-w-0"]}
       [:span {:class ["font-body" "text-body-sm" "font-semibold" "text-text-primary"
                       "group-hover:text-primary-fixed" "transition-colors"
                       "block" "truncate"]}
        name]
       [:span {:class ["font-label" "text-label-xs" "text-on-surface-variant"
                       "tabular-nums"]}
        member-label
        (when mutual? (t :users/mutual))]]]
     [:span {:class (into role-base-classes role-classes)}
      role-label]]))

(defn groups-tab
  "The Groups tab button, mirroring the reusable People tab."
  [{:keys [total active? on-click translator locale]}]
  (let [t (translation/translator-fn translator locale)
        active? (if (some? active?) active? false)]
    [:button (cond-> {:type "button"
                      :role "tab"
                      :id "connections-groups-tab"
                      :aria-selected (if active? "true" "false")
                      :class (tab-classes-for active?)}
               on-click (assoc :data-on:click on-click))
     (t :connections/groups-tab)
     " ("
     [:span {:id "connections-groups-count" :class ["tabular-nums"]}
      (str (or total 0))]
     ")"]))

(defn tablist
  "The People/Groups tab track. Both counts are always rendered so a search or
  Common filter can keep them in sync."
  [{:keys [active-tab people groups directory-url translator locale]}]
  (let [t (translation/translator-fn translator locale)
        groups? (= :groups active-tab)
        people-url (or directory-url (:people-url people))
        groups-url (or directory-url (:groups-url groups))
        people-click (str "$connectionsTab = 'people'; "
                          "@get('" people-url "?patch-mode=inner')")
        groups-click (str "$connectionsTab = 'groups'; "
                          "@get('" groups-url "?patch-mode=inner')")]
    [:div {:id "connections-tablist"
           :role "tablist"
           :aria-label (t :connections/connection-type)
           :class tab-track-classes}
     (people-presentation/people-tab
      (assoc people :active? (not groups?) :on-click people-click))
     (groups-tab {:total (:total groups)
                  :active? groups?
                  :on-click groups-click
                  :translator translator
                  :locale locale})]))

(defn groups-results
  "The Groups grid, empty state and infinite-scroll sentinel."
  [{:keys [groups empty? exhausted? next-offset summary groups-url translator locale]}]
  (let [t (translation/translator-fn translator locale)]
    [:div {:id "connections-groups-results"
           :data-signals (js-literal {:connections-groups-offset (or next-offset 0)
                                      :connections-groups-exhausted (boolean exhausted?)})}
     [:div {:id "connections-groups-grid"
            :class grid-classes
            :style "overflow-anchor: none;"}
      (map #(group-card (assoc % :translator translator :locale locale)) groups)]
     [:div {:id "connections-groups-empty"
            :class (if empty?
                     ["py-8" "text-center" "font-body" "text-body-sm" "text-text-muted"]
                     ["hidden" "py-8" "text-center" "font-body" "text-body-sm"
                      "text-text-muted"])}
      (t :connections/no-matching)]
     [:div {:id "connections-groups-sentinel"
            :class ["pt-2" "flex" "flex-col" "items-center" "justify-center" "gap-2"]
            :data-on-intersect
            (str "$connectionsGroupsOffset > 0 && !$connectionsGroupsExhausted && "
                 "@get('" groups-url "?patch-mode=append')")}
      [:span {:id "connections-groups-summary"
              :class ["font-label" "text-label-xs" "text-text-muted"]}
       summary]]]))

(defn panel
  "The active tab's results panel."
  [{:keys [active-tab people groups]}]
  [:div {:id "connections-panel"}
   (if (= :groups active-tab)
     (groups-results groups)
     (people-presentation/people-results people))])

(defn directory
  "Tabs, the shared debounced search and the active results panel."
  [{:keys [people directory-url] :as model}]
  [:div {:id "connections-directory" :class ["space-y-4"]}
   [:div {:class ["flex" "flex-col" "sm:flex-row" "sm:items-center"
                  "justify-between" "gap-3"]}
    (tablist model)
    (people-presentation/people-search
     (assoc people :people-url (or directory-url (:people-url people))))]
   (panel model)])

(defn common-switch
  "The Common connections switch, pointed at the shared directory endpoint so
  one request refreshes both tab counts and the active panel."
  [{:keys [directory-url people]}]
  (people-presentation/common-connections-switch
   (assoc people :people-url (or directory-url (:people-url people)))))

(defn section
  "The full Connections card: header controls plus the directory."
  [{:keys [create-group-url active-tab common-only? translator locale] :as model}]
  (let [t (translation/translator-fn translator locale)]
    [:section {:id "connections-section"
               :data-signals (js-literal {:connections-tab (name (or active-tab :people))
                                          :connections-common-only (boolean common-only?)})
               :class ["rounded-xl" "bg-surface-container-low" "border" "border-border"
                       "p-5" "sm:p-8" "space-y-5" "min-w-0"]}
     [:div {:class ["flex" "flex-wrap" "items-center" "justify-between" "gap-3"]}
      [:h2 {:class ["font-headline" "text-headline-sm" "text-text-primary"]}
       (t :connections/title)]
      [:div {:class ["flex" "flex-wrap" "items-center" "gap-2.5"]}
       (common-switch model)
       (when create-group-url
         [:a {:href create-group-url
              :id "create-group-link"
              :class ["inline-flex" "items-center" "gap-1.5" "px-3.5" "py-1.5"
                      "min-h-[34px]" "rounded-lg" "bg-surface-container"
                      "hover:bg-surface-container-high" "border"
                      "border-border-gold" "text-primary-fixed" "font-label"
                      "text-label-xs" "uppercase" "tracking-wider"
                      "transition-colors" "whitespace-nowrap"]}
          (layout/icon ["text-[16px]"] "add")
          [:span (t :connections/create-group)]])]]
     (directory model)]))
