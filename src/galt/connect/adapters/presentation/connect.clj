(ns galt.connect.adapters.presentation.connect
  (:require
    [charred.api :as charred]
    [clojure.string :as str]
    [galt.core.views.datastar-helpers :refer [js-literal]]
    [galt.core.views.maps :as maps]
    [galt.core.views.new-layout :as layout]
    [java-time.api :as jt])
  (:import
    (java.time.format DateTimeFormatter)
    (java.util Locale)))

(def ^:private event-date-format
  (DateTimeFormatter/ofPattern "MMM d, uuuu • HH:mm" Locale/US))

(def ^:private month-date-format
  (DateTimeFormatter/ofPattern "MMM uuuu" Locale/US))

(defn- fmt
  [formatter datetime]
  (when datetime (jt/format formatter datetime)))

(defn- selected?
  [types t]
  (or (nil? types) (empty? types) (contains? types t)))

(defn- type-name
  [type]
  (str/capitalize (name type)))

(defn- type-icon
  [type]
  (case type
    :user "person"
    :group "groups"
    :event "event"
    "hub"))

(defn- live-event?
  [{:keys [type format]}]
  (and (= :event type) (not= "online" format)))

(defn- badge-label
  [{:keys [type format] :as hit}]
  (case type
    :user "User"
    :group "Group"
    :event (if (= "online" format) "Event • Online" "Event • Live")
    (type-name type)))

(defn- badge-classes
  [hit]
  (if (live-event? hit)
    ["bg-primary-container" "border" "border-border-gold/40" "text-primary-fixed"]
    ["bg-surface-container" "border" "border-border-subtle" "text-secondary"]))

(defn- size-label
  [{:keys [type members going]}]
  (case type
    :group (when (some? members)
             (str members " " (if (= 1 members) "member" "members")))
    :event (when (some? going) (str going " going"))
    nil))

(defn- date-label
  [{:keys [type created-at start-time]}]
  (case type
    :event (fmt event-date-format start-time)
    :group (when-let [created (fmt month-date-format created-at)]
             (str "Created " created))
    :user (when-let [created (fmt month-date-format created-at)]
            (str "Joined " created))
    nil))

(defn results-count
  [total]
  (str total " " (if (= 1 total) "Hit" "Hits")))

(defn empty-state
  []
  [:p {:class ["py-16" "text-center" "font-label" "text-label-sm" "uppercase"
               "tracking-wider" "text-text-muted"]}
   "No matches"])

(defn- globe-point
  [{:keys [type id title location-label href image] :as hit}]
  {:id (str (name type) "-" id)
   :type (name type)
   :lat (:location-latitude hit)
   :lng (:location-longitude hit)
   :title title
   :location (or location-label "")
   :badge (badge-label hit)
   :date (or (date-label hit) "")
   :size (or (size-label hit) "")
   :href (or href "#")
   :image (or image "")})

(defn globe-points
  [hits]
  (mapv globe-point hits))

(defn globe-points-json
  [points]
  (charred/write-json-str points))

(defn globe-count
  "The spec fixes this copy (\"N Mapped • M Online / Unpinned\"); \"Online\" here
  is deliberate spec wording, not the glossary's User-only term."
  [mapped unmapped]
  (str mapped " Mapped • " unmapped " Online / Unpinned"))

(defn globe-data
  [points]
  [:div {:id "connect-globe-data"
         :class ["hidden"]
         :data-points (globe-points-json points)
         :data-effect "window.GaltConnectGlobe && window.GaltConnectGlobe.setPoints(el)"}])

(defn- view-toggle
  [view-mode]
  (let [list? (not= view-mode "globe")]
    [:div {:class ["inline-flex" "p-1" "rounded-lg" "bg-surface-container-lowest"
                   "border" "border-border-subtle"]
           :role "group"
           :aria-label "Visualization mode"}
     [:button {:type "button"
               :id "connect-view-list"
               :aria-pressed (if list? "true" "false")
               :data-attr:aria-pressed "$viewMode === 'list' ? 'true' : 'false'"
               :data-class:bg-primary "$viewMode === 'list'"
               :data-class:text-on-primary "$viewMode === 'list'"
               :data-class:text-on-surface-variant "!($viewMode === 'list')"
               :data-on:click "$viewMode = 'list'"
               :class (into ["px-3" "py-1.5" "rounded" "font-label" "text-label-sm"
                             "uppercase" "flex" "items-center" "gap-1.5" "transition-all"]
                            (if list?
                              ["bg-primary" "text-on-primary"]
                              ["text-on-surface-variant" "hover:text-text-primary"]))}
      (layout/icon ["text-[16px]"] "view_agenda")
      [:span "List"]]
     [:button {:type "button"
               :id "connect-view-globe"
               :data-globe-option "true"
               :aria-pressed (if list? "false" "true")
               :data-attr:aria-pressed "$viewMode === 'globe' ? 'true' : 'false'"
               :data-class:bg-primary "$viewMode === 'globe'"
               :data-class:text-on-primary "$viewMode === 'globe'"
               :data-class:text-on-surface-variant "!($viewMode === 'globe')"
               :data-on:click "$viewMode = 'globe'; window.GaltConnectGlobe && window.GaltConnectGlobe.show()"
               :class (into ["hidden" "px-3" "py-1.5" "rounded" "font-label" "text-label-sm"
                             "uppercase" "flex" "items-center" "gap-1.5" "transition-all"]
                            (if list?
                              ["text-on-surface-variant" "hover:text-text-primary"]
                              ["bg-primary" "text-on-primary"]))}
      (layout/icon ["text-[16px]"] "public")
      [:span "3D Globe"]]]))

(defn- rotation-toggle
  []
  [:div {:class ["flex" "items-center" "gap-2"]}
   [:span {:class ["font-label" "text-label-sm" "uppercase" "tracking-wider"
                   "text-on-surface-variant"]}
    "Rotate"]
   [:button {:type "button"
             :id "connect-globe-rotate-toggle"
             :role "switch"
             :aria-checked "true"
             :aria-label "Toggle globe rotation"
             :data-attr:aria-checked "$autoRotate ? 'true' : 'false'"
             :data-on:click "$autoRotate = !$autoRotate; window.GaltConnectGlobe && window.GaltConnectGlobe.setAutoRotate($autoRotate)"
             :data-class:bg-primary "$autoRotate"
             :data-class:bg-surface-container-highest "!$autoRotate"
             :class ["w-9" "h-5" "rounded-full" "bg-primary" "relative"
                     "transition-colors" "cursor-pointer"]}
    [:span {:data-class:translate-x-4 "$autoRotate"
            :data-class:bg-text-primary "$autoRotate"
            :data-class:bg-text-muted "!$autoRotate"
            :class ["absolute" "top-[2px]" "left-[2px]" "w-4" "h-4" "rounded-full"
                    "bg-text-primary" "translate-x-4" "transition-transform"]}]]])

(defn- globe-view
  [mapped unmapped view-mode]
  [:div {:id "connect-globe-view"
         :data-class:hidden "$viewMode === 'list'"
         :class (cond-> ["rounded-xl" "bg-surface-container-low" "border" "border-border"
                         "overflow-hidden"]
                  (not= view-mode "globe") (conj "hidden"))}
   [:div {:class ["px-4" "py-3" "border-b" "border-border-subtle" "flex" "flex-wrap"
                  "items-center" "justify-between" "gap-2"]}
    [:span {:class ["font-label" "text-label-sm" "uppercase" "tracking-wider"
                    "text-on-surface-variant"]}
     "3D Network Globe"]
    [:div {:class ["flex" "items-center" "gap-4"]}
     (rotation-toggle)
     [:span {:id "connect-globe-count"
             :class ["font-label" "text-label-sm" "text-secondary"]}
      (globe-count mapped unmapped)]]]
   [:div {:class ["relative" "w-full" "h-90" "sm:h-[460px]"
                  "bg-surface-container-lowest" "overflow-hidden"]}
    (maps/globe
     {:id "connect-globe-canvas"
      :class ["relative" "w-full" "h-full"]
      :aria-label "Interactive 3D globe of Connect Hits"
      :data-effect "window.GaltConnectGlobe && window.GaltConnectGlobe.init(el)"
      :fallback-text "Interactive 3D Globe"})]])

(defn- picture
  [{:keys [type image]}]
  (if image
    [:div {:class ["absolute" "inset-y-0" "left-0" "w-28" "sm:w-32" "overflow-hidden"
                   "pointer-events-none" "img-fade-right"]
           :aria-hidden "true"}
     [:img {:src image
            :alt ""
            :class ["w-full" "h-full" "object-cover" "object-center"
                    "group-hover:scale-105" "transition-transform" "duration-300"]}]]
    [:div {:class ["absolute" "inset-y-0" "left-0" "w-28" "sm:w-32" "overflow-hidden"
                   "pointer-events-none" "flex" "items-center" "justify-center"]
           :aria-hidden "true"}
     [:span {:class ["flex" "items-center" "justify-center" "w-12" "h-12" "rounded-lg"
                     "bg-surface-container" "border" "border-border-subtle" "text-text-muted"]}
      (layout/icon ["text-[24px]"] (type-icon type))]]))

(defn- row-badge
  [hit]
  [:span {:class (into ["inline-flex" "items-center" "justify-center" "h-5" "sm:h-[22px]"
                        "px-2.5" "rounded-full" "font-label" "text-label-xs" "sm:text-label-sm"
                        "leading-none" "uppercase" "whitespace-nowrap" "shrink-0"]
                       (badge-classes hit))}
   (badge-label hit)])

(defn hit-card
  [{:keys [title location-label href] :as hit}]
  (let [size (size-label hit)
        date (date-label hit)]
    [:a {:href href
         :class ["group" "relative" "flex" "items-stretch" "min-h-26" "overflow-hidden"
                 "rounded-xl" "bg-surface-container-low" "border" "border-border"
                 "transition-all" "cursor-pointer" "hover:border-primary/50"]}
     (picture hit)
     [:div {:class ["relative" "z-10" "flex-1" "min-w-0" "pl-19" "sm:pl-25"
                    "pr-3" "sm:pr-4" "py-3" "sm:py-3.5" "flex" "flex-col"
                    "justify-between" "gap-1.5"]}
      [:div {:class ["flex" "items-center" "justify-between" "gap-2" "min-h-[22px]"]}
       [:span {:class ["font-label" "text-label-sm" "text-on-surface-variant" "truncate"]}
        (or location-label "")]
       (row-badge hit)]
      [:div {:class ["flex" "items-center" "justify-between" "gap-2" "my-auto"]}
       [:h2 {:class ["font-headline" "text-body-lg" "sm:text-headline-sm" "font-semibold"
                     "text-text-primary" "leading-snug" "title-clamp-2"
                     "group-hover:text-primary-fixed" "transition-colors"]}
        title]
       (layout/icon ["text-[20px]" "leading-none" "text-text-muted" "group-hover:text-primary-fixed"
                     "group-hover:translate-x-1" "transition-all" "shrink-0"]
                    "arrow_forward")]
      [:div {:class ["flex" "flex-wrap" "items-center" "justify-end" "gap-x-2.5" "gap-y-0.5"
                     "font-label" "text-label-xs" "sm:text-label-sm" "text-right"]}
       [:span {:class ["text-on-surface-variant" "whitespace-nowrap"]} (or date "")]
       (when size
         [:span {:class [(if (live-event? hit) "text-primary-fixed" "text-on-surface-variant")
                         "whitespace-nowrap"]}
          size])]]]))

(defn hit-fragment
  [hits]
  (if (seq hits)
    (map hit-card hits)
    (empty-state)))

(defn- filters-button
  []
  [:button {:type "button"
            :aria-label "Filters"
            :aria-expanded "false"
            :aria-controls "connect-extra-filters"
            :data-attr:aria-expanded "$filtersOpen ? 'true' : 'false'"
            :data-on:click "$filtersOpen = !$filtersOpen"
            :class ["lg:hidden" "group" "inline-flex" "items-center" "gap-1.5" "px-3" "py-1.5"
                    "rounded-lg" "bg-surface-container" "border" "border-border"
                    "text-on-surface-variant" "hover:text-text-primary" "font-label"
                    "text-label-sm" "uppercase" "transition-colors"]}
   (layout/icon ["text-[16px]" "text-secondary"] "tune")
   [:span "Filters"]
   [:span {:class ["material-symbols-outlined" "text-[16px]" "transition-transform"
                   "group-aria-expanded:rotate-180"]}
    "expand_more"]])

(defn- search-field
  [query]
  [:div {:class ["space-y-2"]}
   [:label {:for "connect-search"
            :class ["hidden" "lg:block" "font-label" "text-label-sm" "uppercase"
                    "tracking-wider" "text-on-surface-variant"]}
    "Search"]
   [:div {:class ["flex" "items-center" "gap-2" "px-3" "py-2" "lg:py-2.5" "rounded-lg"
                  "bg-surface-container-lowest" "border" "border-border-subtle"
                  "focus-within:border-primary"]}
    (layout/icon ["text-outline" "text-[18px]"] "search")
    [:input {:id "connect-search"
             :type "text"
             :name "query"
             :value (or query "")
             :placeholder "Name or location..."
             :data-bind "query"
             :data-on:input__debounce.300ms "$offset = 0; @get('/connect?patch-mode=inner')"
             :class ["w-full" "bg-transparent" "border-0" "p-0" "font-body" "text-body-sm"
                     "text-on-surface" "placeholder:text-text-muted" "focus:outline-none"
                     "focus-visible:ring-2" "focus-visible:ring-primary"]}]]])

(defn- segment-button
  [label active-expression action & [padding]]
  [:button {:type "button"
            :data-on:click action
            :data-attr:aria-pressed (str active-expression " ? 'true' : 'false'")
            :data-class:bg-primary active-expression
            :data-class:bg-surface-container (str "!(" active-expression ")")
            :data-class:text-on-primary active-expression
            :data-class:text-on-surface-variant (str "!(" active-expression ")")
            :data-class:border (str "!(" active-expression ")")
            :class ["flex-1" (or padding "py-1.5") "rounded-lg" "bg-surface-container" "border"
                    "border-border" "text-on-surface-variant" "font-label" "text-label-sm"
                    "uppercase" "transition-colors"]}
   label])

(def ^:private refetch "$offset = 0; @get('/connect?patch-mode=inner')")

(defn- event-format-segments
  []
  (let [set-format (fn [format] (str "$eventFormat = '" format "'; " refetch))]
    [:div {:class ["space-y-2"]}
     [:span {:class ["font-label" "text-label-sm" "uppercase" "tracking-wider"
                     "text-on-surface-variant" "block"]}
      "Event Format"]
     [:div {:class ["flex" "items-center" "gap-2"]
            :role "group"
            :aria-label "Event format"}
      (segment-button "All" "$eventFormat === 'all'" (set-format "all") "py-2")
      (segment-button "Live" "$eventFormat === 'live'" (set-format "live") "py-2")
      (segment-button "Online" "$eventFormat === 'online'" (set-format "online") "py-2")]]))

(defn- location-filter
  [labels location-label]
  [:div {:class ["space-y-2" "pt-2" "border-t" "border-border-subtle"]}
   [:label {:for "connect-location"
            :class ["font-label" "text-label-sm" "uppercase" "tracking-wider"
                    "text-on-surface-variant" "block"]}
    "Location"]
   [:select {:id "connect-location"
             :name "location-label"
             :data-bind "locationLabel"
             :data-on:change refetch
             :class ["w-full" "px-3" "py-2.5" "rounded-lg" "bg-surface-container-lowest"
                     "border" "border-border-subtle" "font-body" "text-body-sm"
                     "text-on-surface" "focus:outline-none" "focus-visible:ring-2"
                     "focus-visible:ring-primary" "focus:border-primary"]}
    [:option {:value ""} "All Locations"]
    (for [label labels]
      [:option (cond-> {:value label}
                 (= label location-label) (assoc :selected true))
       label])]])

(defn- mobile-type-segments
  []
  [:div {:class ["flex" "lg:hidden" "items-center" "gap-1.5"]
         :role "group"
         :aria-label "Entity type filter"}
   (segment-button "All" "$user && $group && $event"
                   (str "$user = true; $group = true; $event = true; " refetch))
   (segment-button "Users" "$user && !$group && !$event"
                   (str "$user = true; $group = false; $event = false; " refetch))
   (segment-button "Groups" "!$user && $group && !$event"
                   (str "$user = false; $group = true; $event = false; " refetch))
   (segment-button "Events" "!$user && !$group && $event"
                   (str "$user = false; $group = false; $event = true; " refetch))])

(def ^:private type-labels
  {:user "Users" :group "Groups" :event "Events"})

(defn- desktop-type-filters
  [types counts]
  [:div {:class ["hidden" "lg:block" "space-y-2.5" "pt-2" "border-t" "border-border-subtle"]}
   [:span {:class ["font-label" "text-label-sm" "uppercase" "tracking-wider"
                   "text-on-surface-variant" "block"]}
    "Entity Type"]
   (for [t [:user :group :event]]
     [:label {:class ["flex" "items-center" "justify-between" "p-2.5" "rounded-lg"
                      "bg-surface-container" "border" "border-border-subtle" "cursor-pointer"]}
      [:span {:class ["flex" "items-center" "gap-2.5" "font-body" "text-body-sm"
                      "text-text-primary"]}
       [:input {:type "checkbox"
                :name "types"
                :value (name t)
                :checked (selected? types t)
                :data-bind (name t)
                :data-on:change "$offset = 0; @get('/connect?patch-mode=inner')"
                :class ["w-4" "h-4" "accent-primary"]}]
       [:span (type-labels t)]]
      [:span {:id (str "connect-count-" (name t))
              :class ["font-label" "text-label-sm" "text-text-muted"]}
       (get counts t 0)]])])

(defn- sidebar
  [{:keys [query types counts labels location-label]}]
  [:aside {:class ["lg:col-span-4" "lg:sticky" "lg:top-24" "p-4" "lg:p-6" "rounded-xl"
                   "bg-surface-container-low" "border" "border-border" "space-y-3"
                   "lg:space-y-6"]}
   [:div {:class ["flex" "items-center" "justify-between" "gap-3"]}
    [:div {:class ["space-y-1"]}
     [:span {:class ["hidden" "lg:block" "font-label" "text-label-sm" "uppercase"
                     "tracking-widest" "text-secondary"]}
      "Directory Index"]
     [:h1 {:class ["font-headline" "text-headline-md" "lg:text-headline-lg" "text-text-primary"]}
      "Connect"]
     [:p {:class ["hidden" "lg:block" "font-body" "text-body-sm" "text-on-surface-variant"]}
      "Browse users, local groups, and events across the network."]]
    (filters-button)]
   (search-field query)
   (mobile-type-segments)
   (desktop-type-filters types counts)
   [:div {:id "connect-extra-filters"
          :data-class:hidden "!$filtersOpen"
          :class ["hidden" "lg:block" "space-y-4" "lg:space-y-5"]}
    (event-format-segments)
    (location-filter labels location-label)]])

(def ^:private sort-options
  [["relevance" "Relevance"]
   ["time" "Time"]
   ["location" "Location"]
   ["popularity" "Popularity"]])

(defn- sort-select
  [sort]
  (let [current (if (keyword? sort) (name sort) (or sort "relevance"))]
    [:div {:id "connect-sort-wrapper"
           :data-class:hidden "$viewMode === 'globe'"
           :class ["flex" "items-center" "gap-2"]}
     [:label {:for "connect-sort"
              :class ["font-label" "text-label-sm" "uppercase" "text-on-surface-variant"
                      "hidden" "sm:inline"]}
      "Sort:"]
     [:select {:id "connect-sort"
               :name "sort"
               :aria-label "Sort results"
               :data-bind "sort"
               :data-on:change refetch
               :class ["px-2.5" "sm:px-3" "py-1.5" "rounded-lg" "bg-surface-container-lowest"
                       "border" "border-border-subtle" "font-label" "text-label-sm"
                       "text-on-surface" "focus:outline-none" "focus-visible:ring-2"
                       "focus-visible:ring-primary" "focus:border-primary"]}
      (for [[value label] sort-options]
        [:option (cond-> {:value value}
                   (= value current) (assoc :selected true))
         label])]]))

(defn- results
  [{:keys [hits total sort globe view-mode]}]
  (let [{:keys [mapped unmapped]} (or globe {})
        points (globe-points (:hits globe))
        globe? (= view-mode "globe")]
    [:section {:class ["lg:col-span-8" "space-y-3.5" "lg:space-y-4"]}
     [:div {:class ["flex" "flex-wrap" "items-center" "justify-between" "gap-2" "sm:gap-3"]}
      [:div {:class ["flex" "items-center" "gap-3"]}
       (view-toggle view-mode)
       [:span {:id "connect-count"
               :aria-live "polite"
               :class ["font-label" "text-label-sm" "uppercase" "tracking-wider"
                       "text-on-surface-variant" "hidden" "sm:inline"]}
        (results-count total)]]
      (sort-select sort)]
     [:div#connect-hits {:data-class:hidden "$viewMode === 'globe'"
                        :class (cond-> ["space-y-3"]
                                 globe? (conj "hidden"))}
      (hit-fragment hits)]
     [:div {:class (cond-> ["h-px"]
                     globe? (conj "hidden"))
            :aria-hidden "true"
            :data-class:hidden "$viewMode === 'globe'"
            :data-on-intersect "@get('/connect?patch-mode=append')"}]
     (globe-view (or mapped 0) (or unmapped 0) view-mode)
     (globe-data points)]))

(defn- page-signals
  [{:keys [query types limit next-offset event-format location-label sort view-mode]}]
  (js-literal {:offset (or next-offset 10)
               :limit (or limit 10)
               :query (or query "")
               :user (selected? types :user)
               :group (selected? types :group)
               :event (selected? types :event)
               :event-format (or (some-> event-format name) "all")
               :location-label (or location-label "")
               :sort (or (some-> sort name) "relevance")
               :view-mode (or view-mode "list")
               :auto-rotate true
               :filters-open false}))

(defn present
  [model]
  [:div#connect {:class ["max-w-7xl" "mx-auto" "w-full" "pt-4" "pb-0" "md:py-6"]
                 :data-signals (page-signals model)
                 :data-effect "window.GaltConnectGlobe && window.GaltConnectGlobe.syncUrl({viewMode: $viewMode, query: $query, user: $user, group: $group, event: $event, eventFormat: $eventFormat, locationLabel: $locationLabel, sort: $sort})"}
   [:div {:class ["grid" "grid-cols-1" "lg:grid-cols-12" "gap-5" "lg:gap-8"
                  "items-start"]}
    (sidebar model)
    (results model)]])
