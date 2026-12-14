(ns galt.connect.adapters.presentation.connect
  (:require
    [charred.api :as charred]
    [clojure.string :as str]
    [galt.core.views.datastar-helpers :refer [js-literal]]
    [galt.core.views.maps :as maps]
    [galt.core.views.new-layout :as layout]
    [galt.shared.translation :as translation]
    [java-time.api :as jt])
  (:import
    (java.time.format DateTimeFormatter)
    (java.util Locale)))

(defn- java-locale
  [locale]
  (Locale/forLanguageTag (name (or (translation/normalize-locale locale)
                                   translation/default-locale))))

(defn- event-date-format
  [locale]
  (DateTimeFormatter/ofPattern "MMM d, uuuu • HH:mm" (java-locale locale)))

(defn- month-date-format
  [locale]
  (DateTimeFormatter/ofPattern "MMM uuuu" (java-locale locale)))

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
  [t {:keys [type format]}]
  (case type
    :user (t :connect/user-badge)
    :group (t :connect/group-badge)
    :event (if (= "online" format) (t :connect/event-online-badge) (t :connect/event-live-badge))
    (type-name type)))

(defn- badge-classes
  [hit]
  (if (live-event? hit)
    ["bg-primary-container" "border" "border-border-gold/40" "text-primary-fixed"]
    ["bg-surface-container" "border" "border-border-subtle" "text-secondary"]))

(defn- size-label
  [t {:keys [type members going]}]
  (case type
    :group (when (some? members) (t :connect/members-count members))
    :event (when (some? going) (t :connect/going-count going))
    nil))

(defn- date-label
  [t locale {:keys [type created-at start-time]}]
  (case type
    :event (fmt (event-date-format locale) start-time)
    :group (when-let [created (fmt (month-date-format locale) created-at)]
             (t :connect/created-at created))
    :user (when-let [created (fmt (month-date-format locale) created-at)]
            (t :connect/joined-at created))
    nil))

(defn results-count
  ([total] (results-count total nil nil))
  ([total translator locale]
   ((translation/translator-fn translator locale) :connect/hits-count total)))

(defn empty-state
  ([] (empty-state nil nil))
  ([translator locale]
   [:p {:class ["py-16" "text-center" "font-label" "text-label-sm" "uppercase"
                "tracking-wider" "text-text-muted"]}
    ((translation/translator-fn translator locale) :connect/no-matches)]))

(defn- globe-point
  [t locale {:keys [type id title location-label href image] :as hit}]
  {:id (str (name type) "-" id)
   :type (name type)
   :lat (:location-latitude hit)
   :lng (:location-longitude hit)
   :title title
   :location (or location-label "")
   :badge (badge-label t hit)
   :date (or (date-label t locale hit) "")
   :size (or (size-label t hit) "")
   :href (or href "#")
   :image (or image "")})

(defn globe-points
  ([hits] (globe-points hits nil nil))
  ([hits translator locale]
   (let [t (translation/translator-fn translator locale)]
     (mapv #(globe-point t locale %) hits))))

(defn globe-points-json
  [points]
  (charred/write-json-str points))

(defn globe-count
  "The spec fixes this copy (\"N Mapped • M Online / Unpinned\"); \"Online\" here
  is deliberate spec wording, not the glossary's User-only term."
  ([mapped unmapped] (globe-count mapped unmapped nil nil))
  ([mapped unmapped translator locale]
   ((translation/translator-fn translator locale) :connect/globe-count mapped unmapped)))

(defn globe-data
  [points]
  [:div {:id "connect-globe-data"
         :class ["hidden"]
         :data-points (globe-points-json points)
         :data-effect "window.GaltConnectGlobe && window.GaltConnectGlobe.setPoints(el)"}])

(defn- view-toggle
  [t view-mode]
  (let [list? (not= view-mode "globe")]
    [:div {:class ["inline-flex" "p-1" "rounded-lg" "bg-surface-container-lowest"
                   "border" "border-border-subtle"]
           :role "group"
           :aria-label (t :connect/view-mode-aria)}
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
      [:span (t :connect/view-list)]]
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
      [:span (t :connect/view-globe)]]]))

(defn- rotation-toggle
  [t]
  [:div {:class ["flex" "items-center" "gap-2"]}
   [:span {:class ["font-label" "text-label-sm" "uppercase" "tracking-wider"
                   "text-on-surface-variant"]}
    (t :connect/rotate)]
   [:button {:type "button"
             :id "connect-globe-rotate-toggle"
             :role "switch"
             :aria-checked "true"
             :aria-label (t :connect/rotate-aria)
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
  [t translator locale mapped unmapped view-mode]
  [:div {:id "connect-globe-view"
         :data-class:hidden "$viewMode === 'list'"
         :class (cond-> ["rounded-xl" "bg-surface-container-low" "border" "border-border"
                         "overflow-hidden"]
                  (not= view-mode "globe") (conj "hidden"))}
   [:div {:class ["px-4" "py-3" "border-b" "border-border-subtle" "flex" "flex-wrap"
                  "items-center" "justify-between" "gap-2"]}
    [:span {:class ["font-label" "text-label-sm" "uppercase" "tracking-wider"
                    "text-on-surface-variant"]}
     (t :connect/globe-title)]
    [:div {:class ["flex" "items-center" "gap-4"]}
     (rotation-toggle t)
     [:span {:id "connect-globe-count"
             :class ["font-label" "text-label-sm" "text-secondary"]}
      (globe-count mapped unmapped translator locale)]]]
   [:div {:class ["relative" "w-full" "h-90" "sm:h-[460px]"
                  "bg-surface-container-lowest" "overflow-hidden"]}
    (maps/globe
     {:id "connect-globe-canvas"
      :class ["relative" "w-full" "h-full"]
      :aria-label (t :connect/globe-aria)
      :data-effect "window.GaltConnectGlobe && window.GaltConnectGlobe.init(el)"
      :fallback-text (t :connect/globe-fallback)})]])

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
  [t hit]
  [:span {:class (into ["inline-flex" "items-center" "justify-center" "h-5" "sm:h-[22px]"
                        "px-2.5" "rounded-full" "font-label" "text-label-xs" "sm:text-label-sm"
                        "leading-none" "uppercase" "whitespace-nowrap" "shrink-0"]
                       (badge-classes hit))}
   (badge-label t hit)])

(defn hit-card
  ([hit] (hit-card hit nil nil))
  ([{:keys [title location-label href] :as hit} translator locale]
   (let [t (translation/translator-fn translator locale)
         size (size-label t hit)
         date (date-label t locale hit)]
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
        (row-badge t hit)]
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
           size])]]])))

(defn hit-fragment
  ([hits] (hit-fragment hits nil nil))
  ([hits translator locale]
   (if (seq hits)
     (map #(hit-card % translator locale) hits)
     (empty-state translator locale))))

(defn- filters-button
  [t]
  [:button {:type "button"
            :aria-label (t :connect/filters)
            :aria-expanded "false"
            :aria-controls "connect-extra-filters"
            :data-attr:aria-expanded "$filtersOpen ? 'true' : 'false'"
            :data-on:click "$filtersOpen = !$filtersOpen"
            :class ["lg:hidden" "group" "inline-flex" "items-center" "gap-1.5" "px-3" "py-1.5"
                    "rounded-lg" "bg-surface-container" "border" "border-border"
                    "text-on-surface-variant" "hover:text-text-primary" "font-label"
                    "text-label-sm" "uppercase" "transition-colors"]}
   (layout/icon ["text-[16px]" "text-secondary"] "tune")
   [:span (t :connect/filters)]
   [:span {:class ["material-symbols-outlined" "text-[16px]" "transition-transform"
                   "group-aria-expanded:rotate-180"]}
    "expand_more"]])

(defn- search-field
  [t query]
  [:div {:class ["space-y-2"]}
   [:label {:for "connect-search"
            :class ["hidden" "lg:block" "font-label" "text-label-sm" "uppercase"
                    "tracking-wider" "text-on-surface-variant"]}
    (t :connect/search-label)]
   [:div {:class ["flex" "items-center" "gap-2" "px-3" "py-2" "lg:py-2.5" "rounded-lg"
                  "bg-surface-container-lowest" "border" "border-border-subtle"
                  "focus-within:border-primary"]}
    (layout/icon ["text-outline" "text-[18px]"] "search")
    [:input {:id "connect-search"
             :type "text"
             :name "query"
             :value (or query "")
             :placeholder (t :connect/search-placeholder)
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
  [t]
  (let [set-format (fn [format] (str "$eventFormat = '" format "'; " refetch))]
    [:div {:class ["space-y-2"]}
     [:span {:class ["font-label" "text-label-sm" "uppercase" "tracking-wider"
                     "text-on-surface-variant" "block"]}
      (t :connect/event-format)]
     [:div {:class ["flex" "items-center" "gap-2"]
            :role "group"
            :aria-label (t :connect/event-format-aria)}
      (segment-button (t :connect/all) "$eventFormat === 'all'" (set-format "all") "py-2")
      (segment-button (t :connect/live) "$eventFormat === 'live'" (set-format "live") "py-2")
      (segment-button (t :connect/online) "$eventFormat === 'online'" (set-format "online") "py-2")]]))

(defn- location-filter
  [t labels location-label]
  [:div {:class ["space-y-2" "pt-2" "border-t" "border-border-subtle"]}
   [:label {:for "connect-location"
            :class ["font-label" "text-label-sm" "uppercase" "tracking-wider"
                    "text-on-surface-variant" "block"]}
    (t :connect/location)]
   [:select {:id "connect-location"
             :name "location-label"
             :data-bind "locationLabel"
             :data-on:change refetch
             :class ["w-full" "px-3" "py-2.5" "rounded-lg" "bg-surface-container-lowest"
                     "border" "border-border-subtle" "font-body" "text-body-sm"
                     "text-on-surface" "focus:outline-none" "focus-visible:ring-2"
                     "focus-visible:ring-primary" "focus:border-primary"]}
    [:option {:value ""} (t :connect/all-locations)]
    (for [label labels]
      [:option (cond-> {:value label}
                 (= label location-label) (assoc :selected true))
       label])]])

(defn- mobile-type-segments
  [t]
  [:div {:class ["flex" "lg:hidden" "items-center" "gap-1.5"]
         :role "group"
         :aria-label (t :connect/entity-type-aria)}
   (segment-button (t :connect/all) "$user && $group && $event"
                   (str "$user = true; $group = true; $event = true; " refetch))
   (segment-button (t :connect/users) "$user && !$group && !$event"
                   (str "$user = true; $group = false; $event = false; " refetch))
   (segment-button (t :connect/groups) "!$user && $group && !$event"
                   (str "$user = false; $group = true; $event = false; " refetch))
   (segment-button (t :connect/events) "!$user && !$group && $event"
                   (str "$user = false; $group = false; $event = true; " refetch))])

(defn- type-label
  [t type-key]
  (case type-key
    :user (t :connect/users)
    :group (t :connect/groups)
    :event (t :connect/events)))

(defn- desktop-type-filters
  [t types counts]
  [:div {:class ["hidden" "lg:block" "space-y-2.5" "pt-2" "border-t" "border-border-subtle"]}
   [:span {:class ["font-label" "text-label-sm" "uppercase" "tracking-wider"
                   "text-on-surface-variant" "block"]}
    (t :connect/entity-type)]
   (for [type-key [:user :group :event]]
     [:label {:class ["flex" "items-center" "justify-between" "p-2.5" "rounded-lg"
                      "bg-surface-container" "border" "border-border-subtle" "cursor-pointer"]}
      [:span {:class ["flex" "items-center" "gap-2.5" "font-body" "text-body-sm"
                      "text-text-primary"]}
       [:input {:type "checkbox"
                :name "types"
                :value (name type-key)
                :checked (selected? types type-key)
                :data-bind (name type-key)
                :data-on:change "$offset = 0; @get('/connect?patch-mode=inner')"
                :class ["w-4" "h-4" "accent-primary"]}]
       [:span (type-label t type-key)]]
      [:span {:id (str "connect-count-" (name type-key))
              :class ["font-label" "text-label-sm" "text-text-muted"]}
       (get counts type-key 0)]])])

(defn- sidebar
  [t {:keys [query types counts labels location-label]}]
  [:aside {:class ["lg:col-span-4" "lg:sticky" "lg:top-24" "p-4" "lg:p-6" "rounded-xl"
                   "bg-surface-container-low" "border" "border-border" "space-y-3"
                   "lg:space-y-6"]}
   [:div {:class ["flex" "items-center" "justify-between" "gap-3"]}
    [:div {:class ["space-y-1"]}
     [:span {:class ["hidden" "lg:block" "font-label" "text-label-sm" "uppercase"
                     "tracking-widest" "text-secondary"]}
      (t :connect/directory-index)]
     [:h1 {:class ["font-headline" "text-headline-md" "lg:text-headline-lg" "text-text-primary"]}
      (t :connect/page-title)]
     [:p {:class ["hidden" "lg:block" "font-body" "text-body-sm" "text-on-surface-variant"]}
      (t :connect/subtitle)]]
    (filters-button t)]
   (search-field t query)
   (mobile-type-segments t)
   (desktop-type-filters t types counts)
   [:div {:id "connect-extra-filters"
          :data-class:hidden "!$filtersOpen"
          :class ["hidden" "lg:block" "space-y-4" "lg:space-y-5"]}
    (event-format-segments t)
    (location-filter t labels location-label)]])

(defn- sort-options
  [t]
  [["relevance" (t :connect/sort-relevance)]
   ["time" (t :connect/sort-time)]
   ["location" (t :connect/sort-location)]
   ["popularity" (t :connect/sort-popularity)]])

(defn- sort-select
  [t sort]
  (let [current (if (keyword? sort) (name sort) (or sort "relevance"))]
    [:div {:id "connect-sort-wrapper"
           :data-class:hidden "$viewMode === 'globe'"
           :class ["flex" "items-center" "gap-2"]}
     [:label {:for "connect-sort"
              :class ["font-label" "text-label-sm" "uppercase" "text-on-surface-variant"
                      "hidden" "sm:inline"]}
      (t :connect/sort-label)]
     [:select {:id "connect-sort"
               :name "sort"
               :aria-label (t :connect/sort-aria)
               :data-bind "sort"
               :data-on:change refetch
               :class ["px-2.5" "sm:px-3" "py-1.5" "rounded-lg" "bg-surface-container-lowest"
                       "border" "border-border-subtle" "font-label" "text-label-sm"
                       "text-on-surface" "focus:outline-none" "focus-visible:ring-2"
                       "focus-visible:ring-primary" "focus:border-primary"]}
      (for [[value label] (sort-options t)]
        [:option (cond-> {:value value}
                   (= value current) (assoc :selected true))
         label])]]))

(defn- results
  [t translator locale {:keys [hits total sort globe view-mode]}]
  (let [{:keys [mapped unmapped]} (or globe {})
        points (globe-points (:hits globe) translator locale)
        globe? (= view-mode "globe")]
    [:section {:class ["lg:col-span-8" "space-y-3.5" "lg:space-y-4"]}
     [:div {:class ["flex" "flex-wrap" "items-center" "justify-between" "gap-2" "sm:gap-3"]}
      [:div {:class ["flex" "items-center" "gap-3"]}
       (view-toggle t view-mode)
       [:span {:id "connect-count"
               :aria-live "polite"
               :class ["font-label" "text-label-sm" "uppercase" "tracking-wider"
                       "text-on-surface-variant" "hidden" "sm:inline"]}
        (results-count total translator locale)]]
      (sort-select t sort)]
     [:div#connect-hits {:data-class:hidden "$viewMode === 'globe'"
                        :class (cond-> ["space-y-3"]
                                 globe? (conj "hidden"))}
      (hit-fragment hits translator locale)]
     [:div {:class (cond-> ["h-px"]
                     globe? (conj "hidden"))
            :aria-hidden "true"
            :data-class:hidden "$viewMode === 'globe'"
            :data-on-intersect "@get('/connect?patch-mode=append')"}]
     (globe-view t translator locale (or mapped 0) (or unmapped 0) view-mode)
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
  [{:keys [translator locale] :as model}]
  (let [t (translation/translator-fn translator locale)]
    [:div#connect {:class ["max-w-7xl" "mx-auto" "w-full" "pt-4" "pb-0" "md:py-6"]
                   :data-signals (page-signals model)
                   :data-effect "window.GaltConnectGlobe && window.GaltConnectGlobe.syncUrl({viewMode: $viewMode, query: $query, user: $user, group: $group, event: $event, eventFormat: $eventFormat, locationLabel: $locationLabel, sort: $sort})"}
     [:div {:class ["grid" "grid-cols-1" "lg:grid-cols-12" "gap-5" "lg:gap-8"
                    "items-start"]}
      (sidebar t model)
      (results t translator locale model)]]))
