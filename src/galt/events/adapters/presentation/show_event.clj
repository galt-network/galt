(ns galt.events.adapters.presentation.show-event
  (:require
   [cheshire.core :as json]
   [clojure.string :as str]
   [galt.core.adapters.presentation-helpers :refer [render-markdown]]
   [galt.core.adapters.time-helpers :as th]
   [galt.core.views.maps :as maps]
   [galt.core.views.new-layout :as layout]
   [galt.shared.translation :as translation]))

(def ^:private card-classes
  ["rounded-xl" "bg-surface-container-low" "border" "border-border"])

(def ^:private primary-cta-classes
  ["w-full" "inline-flex" "items-center" "justify-center" "gap-2"
   "py-2.5" "px-4" "rounded-lg" "bg-primary" "hover:bg-primary-fixed"
   "text-on-primary" "font-label" "text-label-sm" "font-bold"
   "uppercase" "tracking-wider" "transition-colors" "cursor-pointer"])

(def ^:private secondary-button-classes
  ["inline-flex" "items-center" "justify-center" "gap-2"
   "px-4" "py-2" "rounded-lg" "bg-surface-container-high"
   "hover:bg-surface-container-highest" "border" "border-border"
   "font-label" "text-label-sm" "uppercase" "tracking-wider"
   "text-text-primary" "transition-colors" "cursor-pointer"])

(defn- format-badge
  [t event-type]
  (if (= "online" event-type)
    [:span {:class ["inline-flex" "items-center" "gap-1.5" "px-3" "py-1" "rounded-full"
                    "bg-surface-container-lowest/90" "border" "border-border-subtle"
                    "text-secondary" "font-label" "text-label-xs" "uppercase"
                    "tracking-wider" "backdrop-blur-md"]}
     (layout/icon ["text-[15px]"] "videocam")
     (t :events/online-event)]
    [:span {:class ["inline-flex" "items-center" "gap-1.5" "px-3" "py-1" "rounded-full"
                    "bg-primary-container" "border" "border-border-gold"
                    "text-on-primary-container" "font-label" "text-label-xs" "uppercase"
                    "tracking-wider" "backdrop-blur-md"]}
     (layout/icon ["text-[15px]"] "location_on")
     (t :events/live-event)]))

(defn- top-bar
  [t translator locale {:keys [back-href creator? edit-href scheduled? event]}]
  [:div {:class ["flex" "flex-wrap" "items-center" "justify-between" "gap-3"]}
   [:a {:href (or back-href "/connect")
        :class ["inline-flex" "items-center" "gap-1.5" "font-label" "text-label-sm"
                "uppercase" "tracking-wider" "text-text-muted"
                "hover:text-primary-fixed" "transition-colors"]}
    (layout/icon ["text-[18px]"] "arrow_back")
    (t :events/back-to-connect)]
   [:div {:class ["flex" "flex-wrap" "items-center" "gap-2.5"]}
    (when scheduled?
      [:span {:class ["inline-flex" "items-center" "gap-1.5" "px-3" "py-1.5" "rounded-full"
                      "bg-primary-container" "border" "border-border-gold"
                      "text-on-primary-container" "font-label" "text-label-xs"
                      "uppercase" "tracking-wider" "tabular-nums"]}
       (layout/icon ["text-[15px]"] "schedule")
       (t :events/scheduled-badge (th/short-format-with-time (:publish-at event) translator locale))])
    (when (:hidden event)
      [:span {:class ["inline-flex" "items-center" "gap-1.5" "px-3" "py-1.5" "rounded-full"
                      "bg-surface-container" "border" "border-border-subtle"
                      "text-text-muted" "font-label" "text-label-xs"
                      "uppercase" "tracking-wider"]}
       (layout/icon ["text-[15px]"] "visibility_off")
       (t :events/hidden-badge)])
    (when (and creator? edit-href)
      [:a {:href edit-href :class secondary-button-classes}
       (layout/icon ["text-[17px]" "text-primary-fixed"] "edit")
       (t :events/edit-event)])]])

(defn- host-pill
  [t {:keys [name avatar-url href]}]
  (when name
    [:div {:class ["flex" "flex-wrap" "items-center" "gap-3"]}
     [:a {:href href
          :class ["inline-flex" "items-center" "gap-2.5" "pl-1.5" "pr-3.5" "py-1.5"
                  "rounded-full" "bg-surface-container" "hover:bg-surface-container-high"
                  "border" "border-border-subtle" "transition-colors"]}
      [:img {:src avatar-url
             :alt name
             :class ["w-6" "h-6" "rounded-full" "object-cover" "border" "border-border-subtle"]}]
      [:span {:class ["font-body" "text-body-sm" "text-text-muted"]} (t :events/hosted-by)]
      [:span {:class ["font-body" "text-body-sm" "font-semibold" "text-text-primary"]} name]]]))

(defn- hero-card
  [t {:keys [event picture-url host]}]
  [:article {:class (conj card-classes "overflow-hidden")}
   [:div {:class ["relative" "h-56" "sm:h-72" "lg:h-80" "w-full" "bg-surface-container-lowest" "overflow-hidden"]}
    [:img {:src picture-url
           :alt (:name event)
           :class ["w-full" "h-full" "object-cover"]}]
    [:div {:class ["absolute" "inset-0" "bg-gradient-to-t"
                   "from-surface-container-lowest/90" "via-surface-container-lowest/20" "to-transparent"]}]
    [:div {:class ["absolute" "top-4" "left-4"]}
     (format-badge t (:type event))]]
   [:div {:class ["p-5" "sm:p-6" "lg:p-8" "space-y-5"]}
    [:h1 {:class ["font-headline" "text-headline-md" "sm:text-headline-lg" "text-text-primary"]}
     (:name event)]
    (host-pill t host)
    [:div {:class ["pt-4" "border-t" "border-border-subtle"]}
     [:div {:class ["lesson-article" "text-body-md" "text-on-surface-variant"]}
      (render-markdown (or (:description event) ""))]]]])

(defn- detail-row
  [icon-name icon-color label value]
  [:div {:class ["flex" "items-start" "gap-3"]}
   [:div {:class ["mt-0.5" "shrink-0"]}
    (layout/icon ["text-[20px]" icon-color] icon-name)]
   [:div {:class ["min-w-0" "space-y-0.5"]}
    [:p {:class ["font-label" "text-label-xs" "uppercase" "tracking-wider" "text-text-muted"]}
     label]
    value]])

(defn- live-location-block
  [t event {:keys [name country-name] :as location}]
  (let [primary-line (or (not-empty name) country-name)
        secondary-line (when (and (not (str/blank? country-name))
                                  (not= country-name primary-line))
                         country-name)]
    [:div {:class ["pt-4" "border-t" "border-border-subtle" "space-y-3"]}
     (detail-row
      "location_on"
      "text-primary-fixed"
      (t :events/location)
      [:div {:class ["space-y-0.5"]}
       (when primary-line
         [:p {:class ["font-body" "text-body-md" "font-medium" "text-text-primary"]}
          primary-line])
       (when secondary-line
         [:p {:class ["font-body" "text-body-sm" "text-text-muted"]}
          secondary-line])])
     (when-let [markup (maps/location-map {:id "event-view-map"
                                           :class ["h-56" "w-full" "rounded-lg" "overflow-hidden"
                                                   "border" "border-border-subtle" "z-0"]
                                           :aria-label (t :events/location-map-for (:name event))
                                           :location location
                                           :title (:name event)
                                           :subtitle (or primary-line "")})]
       [:div {:class ["relative"]} markup])]))

(defn- online-join-block
  [t {:keys [event signed-in? login-url]}]
  (when-not (str/blank? (:join-url event))
    [:div {:class ["pt-4" "border-t" "border-border-subtle"]}
     (detail-row
      "videocam"
      "text-secondary"
      (t :events/where-to-join-heading)
      (if signed-in?
        [:a {:href (:join-url event)
             :target "_blank"
             :rel "noopener noreferrer"
             :class ["inline-flex" "items-start" "gap-1.5" "font-body" "text-body-sm"
                     "text-secondary" "hover:underline" "break-all"]}
         [:span (:join-url event)]
         (layout/icon ["text-[15px]" "shrink-0" "mt-0.5"] "open_in_new")]
        [:a {:href (or login-url "/login")
             :class ["inline-flex" "items-center" "gap-1.5" "font-body" "text-body-sm"
                     "text-secondary" "hover:underline"]}
         (layout/icon ["text-[16px]"] "lock")
         (t :events/login-to-view-join)]))]))

(defn- rsvp-label
  [t rsvp]
  (if (pos? (:companions rsvp))
    (t :events/going-with-companions (:companions rsvp))
    (t :events/going-just-me)))

(defn- rsvp-block
  [t {:keys [going-count rsvp signed-in? ended?]}]
  [:div {:class ["pt-4" "border-t" "border-border-subtle" "space-y-3"]}
   [:div {:class ["flex" "items-center" "justify-between"]}
    [:span {:class ["font-label" "text-label-xs" "uppercase" "tracking-wider" "text-text-muted"]}
     (t :events/attendance)]
    [:span {:class ["inline-flex" "items-center" "gap-1.5" "font-label" "text-label-sm"
                    "text-text-primary" "tabular-nums"]}
     (layout/icon ["text-[16px]" "text-primary-fixed"] "groups")
     (t :events/going-count going-count)]]
   (cond
     ended?
     [:p {:class ["font-label" "text-label-xs" "uppercase" "tracking-wider"
                  "text-text-muted" "text-center" "py-2" "rounded-lg"
                  "bg-surface-container" "border" "border-border-subtle"]}
      (t :events/event-has-ended)]

     signed-in?
     [:button {:type "button"
               :id "open-rsvp-modal"
               :data-on:click "$rsvpModalOpen = true"
               :class (if rsvp
                        primary-cta-classes
                        (into ["w-full" "py-2.5"] secondary-button-classes))}
      (layout/icon ["text-[18px]" (when-not rsvp "text-primary-fixed")]
                   (if rsvp "check_circle" "event"))
      (if rsvp (rsvp-label t rsvp) (t :events/rsvp-to-event))])])

(defn- rsvp-modal
  [t {:keys [rsvp rsvp-action initial-companions]}]
  (let [one-str (t :events/me-and-people 1)
        ;; Use prefix + singular/plural in Datastar expression for live slider updates
        singular-js (json/generate-string (t :events/person-singular))
        plural-js (json/generate-string (t :events/person-plural))
        prefix-js (json/generate-string (str/replace one-str #"1 .*$" ""))]
    [:dialog {:id "rsvp-modal"
              :aria-labelledby "rsvp-modal-title"
              :class ["m-auto" "w-[calc(100%-2rem)]" "max-w-md" "rounded-xl"
                      "border" "border-border-gold/40" "bg-surface-container-low"
                      "text-text-primary" "shadow-2xl" "p-0"
                      "backdrop:bg-canvas-base/80" "backdrop:backdrop-blur-md"]
              :data-effect "$rsvpModalOpen ? (el.open || el.showModal()) : (el.open && el.close())"
              :data-on:close "$rsvpModalOpen = false"
              :data-on:click "evt.target === el && ($rsvpModalOpen = false)"}
     [:div {:class ["p-5" "sm:p-6" "space-y-5"]}
      [:div {:class ["flex" "items-center" "justify-between" "gap-3"]}
       [:div {:class ["flex" "items-center" "gap-2"]}
        (layout/icon ["text-[20px]" "text-primary-fixed"] "event_available")
        [:h3 {:id "rsvp-modal-title"
              :class ["font-headline" "text-headline-sm" "text-text-primary"]}
         (if rsvp (t :events/update-rsvp) (t :events/rsvp-to-event))]]
       [:button {:type "button"
                 :aria-label (t :events/close)
                 :data-on:click "$rsvpModalOpen = false"
                 :class ["p-1" "rounded" "text-text-muted" "hover:text-text-primary"
                         "hover:bg-surface-container-high" "transition-colors" "cursor-pointer"]}
        (layout/icon ["text-[20px]"] "close")]]
      [:div {:class ["space-y-3"]}
       [:div {:class ["flex" "items-center" "justify-between" "gap-2"]}
        [:label {:for "rsvp-companions-slider"
                 :class ["font-label" "text-label-xs" "uppercase" "tracking-wider" "text-on-surface-variant"]}
         (t :events/bringing-guests)]
        [:span {:class ["inline-flex" "items-center" "px-2.5" "py-0.5" "rounded-full"
                        "bg-primary-container" "border" "border-border-gold"
                        "font-label" "text-label-sm" "text-on-primary-container" "tabular-nums"]
                :data-text "$rsvpCompanions"}
         (str initial-companions)]]
       [:input {:id "rsvp-companions-slider"
                :type "range"
                :min 0
                :max 9
                :step 1
                :value (str initial-companions)
                :data-bind:rsvp-companions ""
                :class ["w-full" "accent-primary" "cursor-pointer"]}]
       [:div {:class ["flex" "justify-between" "font-label" "text-label-xs" "text-text-muted" "tabular-nums"]}
        (for [n (range 10)]
          [:span (str n)])]]
      [:div {:class ["grid" "grid-cols-1" "sm:grid-cols-2" "gap-2.5"]}
       [:form {:method "POST" :action rsvp-action}
        [:input {:type "hidden" :name "companions" :value "0"}]
        [:button {:type "submit"
                  :class (into ["w-full" "py-2.5"] secondary-button-classes)}
         (t :events/just-me)]]
       [:form {:method "POST" :action rsvp-action}
        [:input {:type "hidden"
                 :name "companions"
                 :value (str initial-companions)
                 :data-attr:value "$rsvpCompanions"}]
        [:button {:type "submit"
                  :data-attr:disabled "Number($rsvpCompanions) === 0"
                  :class (into primary-cta-classes
                               ["disabled:opacity-40" "disabled:cursor-not-allowed"
                                "disabled:hover:bg-primary"])}
         [:span {:data-text (str prefix-js " + $rsvpCompanions + ' ' + (Number($rsvpCompanions) === 1 ? " singular-js " : " plural-js ")")}
          (t :events/me-and-people initial-companions)]]]]
      (when rsvp
        [:div {:class ["pt-3" "border-t" "border-border-subtle"]}
         [:form {:method "POST" :action rsvp-action}
          [:input {:type "hidden" :name "_method" :value "DELETE"}]
          [:button {:type "submit"
                    :class ["w-full" "py-2" "px-4" "rounded-lg"
                            "border" "border-status-error/40" "hover:bg-surface-container-high"
                            "font-label" "text-label-xs" "uppercase" "tracking-wider"
                            "text-status-error" "transition-colors" "cursor-pointer"]}
           (t :events/cancel-rsvp)]]])]]))

(defn- details-sidebar
  [t translator locale {:keys [event location] :as model}]
  [:aside {:class ["lg:col-span-4" "lg:sticky" "lg:top-24" "space-y-5"]}
   [:div {:class (into card-classes ["p-5" "sm:p-6" "space-y-5"])}
    [:h2 {:class ["font-headline" "text-headline-sm" "text-text-primary"]}
     (t :events/event-details)]
    [:div {:class ["space-y-3.5"]}
     (detail-row
      "schedule"
      "text-primary-fixed"
      (t :events/start-time)
      [:p {:class ["font-label" "text-label-md" "text-text-primary" "tabular-nums"]}
       (th/short-format-with-time (:start-time event) translator locale)])
     (when (:end-time event)
       (detail-row
        "event_available"
        "text-secondary"
        (t :events/end-time)
        [:p {:class ["font-label" "text-label-md" "text-text-primary" "tabular-nums"]}
         (th/short-format-with-time (:end-time event) translator locale)]))]
    (when (and (= "live" (:type event)) location)
      (live-location-block t event location))
    (when (= "online" (:type event))
      (online-join-block t model))
    (rsvp-block t model)]])

(defn present
  [{:keys [comment-action error rsvp signed-in? ended? translator locale] :as model}]
  (let [t (translation/translator-fn translator locale)
        initial-companions (if rsvp (:companions rsvp) 1)]
    [:div {:class ["max-w-7xl" "mx-auto" "pt-4" "pb-6" "md:py-6" "space-y-6"]
           :data-signals (json/generate-string {:rsvpModalOpen false
                                                :rsvpCompanions initial-companions})}
     (top-bar t translator locale model)
     (when error
       [:div {:role "alert"
              :class ["flex" "items-center" "gap-2.5" "rounded-lg" "border" "border-status-error/40"
                      "bg-surface-container-low" "px-4" "py-3" "font-body" "text-body-sm"
                      "text-status-error"]}
        (layout/icon ["text-[18px]" "shrink-0"] "error")
        [:span (translation/translate-error translator locale error)]])
     [:div {:class ["grid" "grid-cols-1" "lg:grid-cols-12" "gap-6" "lg:gap-8" "items-start"]}
      [:div {:class ["lg:col-span-8" "space-y-6"]}
       (hero-card t model)
       [:section {:id "comments"
                  :data-init comment-action
                  :class (into card-classes ["p-5" "sm:p-6" "lg:p-8"])}
        [:p {:class ["font-body" "text-body-sm" "text-text-muted"]}
         (t :events/loading-discussion)]]]
      (details-sidebar t translator locale model)]
     (when (and signed-in? (not ended?))
       (rsvp-modal t (assoc model :initial-companions initial-companions)))]))
