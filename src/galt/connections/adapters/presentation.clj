(ns galt.connections.adapters.presentation
  (:require
   [galt.core.views.datastar-helpers :refer [js-literal]]
   [galt.core.views.new-layout :as layout]))

(def ^:private action-classes
  ["inline-flex" "items-center" "justify-center" "gap-2" "px-4" "py-2.5"
   "min-h-[44px]" "rounded-lg" "font-label" "text-label-sm" "uppercase"
   "tracking-wider" "transition-colors" "shrink-0" "w-full" "sm:w-auto"])

(def ^:private primary-action-classes
  (into action-classes
        ["bg-primary" "hover:bg-primary-fixed" "text-on-primary"]))

(def ^:private quiet-action-classes
  (into action-classes
        ["bg-surface-container" "border" "border-border-subtle"
         "text-on-surface-variant"]))

(def ^:private connected-action-classes
  (into action-classes
        ["bg-primary-container" "border" "border-border-gold"
         "text-on-primary-container"]))

(def ^:private card-classes
  ["flex" "items-center" "justify-between" "gap-2.5" "p-3" "rounded-lg"
   "bg-surface-container" "border" "border-border-subtle"
   "hover:border-primary/50" "transition-colors" "group" "min-w-0"])

(def ^:private person-avatar-classes
  ["w-10" "h-10" "rounded-full" "object-cover" "border" "border-border-gold"
   "shrink-0"])

(def ^:private grid-classes
  ["grid" "grid-cols-1" "sm:grid-cols-2" "lg:grid-cols-3" "gap-3"])

(defn person-card
  "One accepted Connection. `:name`, `:handle-label`, `:href`, `:avatar-url`
  and `:mutual?` come from people-view-model."
  [{:keys [name handle-label href avatar-url mutual?]}]
  [:a {:href href :class card-classes}
   [:div {:class ["flex" "items-center" "gap-3" "min-w-0"]}
    [:img {:src avatar-url :alt "" :class person-avatar-classes}]
    [:div {:class ["min-w-0"]}
     [:span {:class ["font-body" "text-body-sm" "font-semibold" "text-text-primary"
                     "group-hover:text-primary-fixed" "transition-colors"
                     "block" "truncate"]}
      name]
     (when handle-label
       [:span {:class ["font-label" "text-label-xs" "text-secondary"
                       "block" "truncate"]}
        handle-label])]]
   (when mutual?
     [:span {:class ["material-symbols-outlined" "text-[16px]" "text-primary-fixed"
                     "shrink-0"]
             :title "Common connection"
             :aria-label "Common connection"}
      "handshake"])])

(defn connection-action
  "The banner control for another User's Profile. Returns nil for :self and
  :anonymous so the caller can render Edit Profile or nothing."
  [{:keys [state connect-url accept-url]}]
  (case state
    :none
    [:div {:id "profile-connection-action" :class ["shrink-0"]}
     [:button {:type "button"
               :class primary-action-classes
               :data-on:click (str "@post('" connect-url "')")}
      (layout/icon ["text-[16px]"] "person_add")
      [:span "Connect"]]]

    :pending-outgoing
    [:div {:id "profile-connection-action" :class ["shrink-0"]}
     [:button {:type "button" :disabled true :aria-disabled "true"
               :class quiet-action-classes}
      (layout/icon ["text-[16px]"] "schedule")
      [:span "Pending"]]]

    :pending-incoming
    [:div {:id "profile-connection-action" :class ["shrink-0"]}
     [:button {:type "button"
               :class primary-action-classes
               :data-on:click (str "@post('" accept-url "')")}
      (layout/icon ["text-[16px]"] "handshake")
      [:span "Accept connection"]]]

    :connected
    [:div {:id "profile-connection-action" :class ["shrink-0"]}
     [:span {:class connected-action-classes :aria-disabled "true"}
      (layout/icon ["text-[16px]"] "check_circle")
      [:span "Connected"]]]

    nil))

(defn people-tab
  "The reusable People tab button. Place it in the Connections tablist next to
  the Groups tab, or use people-section for the whole People panel."
  [{:keys [total active? on-click]}]
  (let [active? (if (some? active?) active? true)]
    [:button (cond-> {:type "button"
                      :role "tab"
                      :id "connections-people-tab"
                      :aria-selected (if active? "true" "false")
                      :class (if active?
                               ["px-4" "py-1.5" "rounded-md" "font-label" "text-label-xs"
                                "uppercase" "tracking-wider" "transition-colors"
                                "whitespace-nowrap" "bg-primary" "text-on-primary"]
                               ["px-4" "py-1.5" "rounded-md" "font-label" "text-label-xs"
                                "uppercase" "tracking-wider" "transition-colors"
                                "whitespace-nowrap" "text-text-muted" "hover:text-text-primary"])}
               on-click (assoc :data-on:click on-click))
     "People ("
     [:span {:id "connections-people-count" :class ["tabular-nums"]}
      (str (or total 0))]
     ")"]))

(defn people-search
  "The debounced People filter. Sends `connectionsQuery` and resets paging."
  [{:keys [query people-url]}]
  [:div {:class ["flex" "items-center" "gap-2" "px-3.5" "py-2" "rounded-lg"
                 "bg-surface-container-lowest" "border" "border-border-subtle"
                 "focus-within:border-primary" "w-full" "sm:w-64"]}
   (layout/icon ["text-[16px]" "text-outline" "shrink-0"] "search")
   [:input {:id "connections-people-search"
            :type "text"
            :name "connections-query"
            :autocomplete "off"
            :value (or query "")
            :placeholder "Filter by name or @handle..."
            :class ["w-full" "bg-transparent" "border-0" "p-0" "font-body"
                    "text-body-sm" "text-on-surface" "placeholder:text-text-muted"
                    "focus:outline-none" "focus-visible:ring-2"
                    "focus-visible:ring-primary"]
            :data-bind "connectionsQuery"
            :data-on:input__debounce.300ms
            (str "$connectionsOffset = 0; @get('" people-url "?patch-mode=inner')")}]])

(defn common-connections-switch
  "The mutual-only filter switch. Rendered only when a signed-in User views
  another User's Profile (`:show-common?`)."
  [{:keys [show-common? common-only? people-url]}]
  (when show-common?
    [:button {:type "button"
              :id "common-connections-switch"
              :role "switch"
              :aria-checked (if common-only? "true" "false")
              :class ["inline-flex" "items-center" "gap-2.5" "px-3" "py-1.5"
                      "rounded-full" "bg-surface-container" "border"
                      "border-border-subtle" "hover:border-primary/50"
                      "transition-colors" "cursor-pointer" "select-none"]
              :data-on:click
              (str "$connectionsCommonOnly = !$connectionsCommonOnly; "
                   "$connectionsOffset = 0; "
                   "@get('" people-url "?patch-mode=inner')")}
     [:span {:class ["font-label" "text-label-xs" "uppercase" "tracking-wider"
                     "text-on-surface-variant"]}
      "Common connections"]
     [:span {:class ["relative" "inline-flex" "items-center" "w-9" "h-5"
                     "rounded-full" "border" "transition-colors" "shrink-0"
                     (if common-only?
                       "bg-primary border-primary"
                       "bg-surface-container-highest border-border")]}
      [:span {:class ["inline-block" "w-3.5" "h-3.5" "rounded-full"
                      "transition-transform" "duration-200"
                      (if common-only?
                        "translate-x-4 bg-on-primary"
                        "translate-x-0.5 bg-text-muted")]}]]]))

(defn people-results
  "The People grid, empty state and infinite-scroll sentinel. The root carries
  the paging signals and is the outer-patch target for search and filtering."
  [{:keys [people empty? exhausted? next-offset common-only? summary people-url]}]
  [:div {:id "connections-people-results"
         :data-signals (js-literal {:connections-offset (or next-offset 0)
                                    :connections-exhausted (boolean exhausted?)
                                    :connections-common-only (boolean common-only?)})}
   [:div {:id "connections-people-grid"
          :class grid-classes
          :style "overflow-anchor: none;"}
    (map person-card people)]
   [:div {:id "connections-people-empty"
          :class (if empty?
                   ["py-8" "text-center" "font-body" "text-body-sm" "text-text-muted"]
                   ["hidden" "py-8" "text-center" "font-body" "text-body-sm"
                    "text-text-muted"])}
    "No matching connections found."]
   [:div {:id "connections-people-sentinel"
          :class ["pt-2" "flex" "flex-col" "items-center" "justify-center" "gap-2"]
          :data-on-intersect
          (str "$connectionsOffset > 0 && !$connectionsExhausted && "
               "@get('" people-url "?patch-mode=append')")}
    [:span {:id "connections-people-summary"
            :class ["font-label" "text-label-xs" "text-text-muted"]}
     summary]]])

(defn people-section
  "Search, Common connections switch and People results in one panel. Compose
  the tablist yourself if the Groups tab shares the row."
  [model]
  [:div {:class ["space-y-4"]}
   (common-connections-switch model)
   (people-search model)
   (people-results model)])

(defn people-fragment
  "A standalone People tab plus panel, used as the non-Datastar response of the
  People endpoint and as an easy mount point for Profile View."
  [model]
  [:div {:id "connections-people-component" :class ["space-y-4"]}
   (people-tab model)
   (people-section model)])

