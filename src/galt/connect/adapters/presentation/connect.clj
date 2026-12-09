(ns galt.connect.adapters.presentation.connect
  (:require
    [clojure.string :as str]
    [galt.core.views.datastar-helpers :refer [js-literal]]
    [galt.core.views.new-layout :as layout]))

(def ^:private field-classes
  ["px-3.5" "py-2.5" "rounded" "bg-surface-container-lowest" "border" "border-border-subtle"
   "font-body" "text-body-md" "text-on-surface" "placeholder:text-text-muted"
   "focus:border-primary" "focus:outline-none"])

(defn- type-checked?
  [types t]
  (or (nil? types) (contains? types t)))

(defn near-me-notice
  [dropped?]
  (when dropped?
    [:p {:class ["font-body" "text-body-sm" "text-status-error"]} "Near me was dropped"]))

(defn hit-card
  [hit]
  (let [title-classes ["font-headline" "text-headline-sm" "text-text-primary"]]
    [:article {:class ["flex" "flex-col" "gap-2" "p-5" "rounded-xl" "border" "border-border"
                       "bg-surface-container-low"]}
     [:span {:class ["font-label" "text-label-sm" "uppercase" "tracking-wider" "text-primary-fixed"]}
      (str/capitalize (name (:type hit)))]
     (if-let [href (:href hit)]
       [:a {:href href :class (conj title-classes "hover:text-primary-fixed")} (:title hit)]
       [:span {:class title-classes} (:title hit)])
     (when-let [snippet (:snippet hit)]
       [:p {:class ["font-body" "text-body-sm" "text-on-surface-variant"]} snippet])]))

(def ^:private refetch-inner
  "$offset = 0; @get('/connect?patch-mode=inner')")

(def ^:private dismiss-location
  (str "$geo = 'off'; $lat = null; $lng = null; $label = ''; " refetch-inner))

(def ^:private near-me
  (str "$geo = ''; $lat = null; $lng = null; $label = ''; " refetch-inner))

(defn location-bar
  [location]
  [:div#connect-location
   (if location
     [:div
      [:input {:type "hidden" :name "lat" :value (:lat location) :data-bind "lat"}]
      [:input {:type "hidden" :name "lng" :value (:lng location) :data-bind "lng"}]
      [:input {:type "hidden" :name "label" :value (:label location) :data-bind "label"}]
      [:input {:type "hidden" :name "radius" :value (:radius-km location) :data-bind "radius"}]
      [:div {:class ["inline-flex" "items-center" "gap-1.5" "px-3" "py-1.5" "rounded-full"
                     "font-label" "text-label-sm" "text-text-primary" "border" "border-border"
                     "bg-surface-container-high"]}
       (layout/icon ["text-[16px]" "text-primary-fixed"] "location_on")
       [:span (:label location)]
       [:a {:href "/connect?geo=off" :aria-label "Remove location"
            :class ["cursor-pointer" "hover:text-status-error"]
            :data-on:click__prevent dismiss-location}
        (layout/icon ["text-[16px]"] "close")]]]
     [:a {:href "/connect" :class layout/secondary-button-classes
          :data-on:click__prevent near-me}
      (layout/icon ["text-[18px]"] "near_me")
      "Near me"])])

(defn- type-flag-signals
  [types]
  (into {} (map (fn [t] [t (type-checked? types t)]) [:user :group :event :post])))

(defn- page-signals
  [model]
  (let [loc (:location model)]
    (js-literal (merge {:offset (or (:next-offset model) 10)
                        :limit (or (:limit model) 10)
                        :query (or (:query model) "")
                        :period (or (:period model) "all")
                        :lat (:lat loc)
                        :lng (:lng loc)
                        :label (or (:label loc) "")
                        :radius (or (:radius-km loc) 100)
                        :geo (if loc "" "off")}
                       (type-flag-signals (:types model))))))

(defn present
  [model]
  [:div#connect {:class ["max-w-3xl"] :data-signals (page-signals model)}
   [:h1 {:class ["font-headline" "text-headline-lg" "text-text-primary"]} "Connect"]
   [:form {:action "/connect" :method "get" :class ["mt-6" "flex" "flex-col" "gap-4"]}
    (location-bar (:location model))
    [:div {:class ["flex" "gap-2"]}
     [:div {:class ["relative" "flex-1"]}
      [:input {:class (conj field-classes "w-full" "pl-10")
               :placeholder "Search" :name "query" :data-bind "query" :value (:query model)}]
      (layout/icon ["absolute" "left-3.5" "top-1/2" "-translate-y-1/2" "text-[20px]"
                    "text-text-muted"]
                   "search")]
     [:button {:type "submit" :class layout/primary-button-classes} "Search"]]
    [:div {:class ["flex" "flex-wrap" "items-center" "gap-x-5" "gap-y-2"]}
     (for [t [:user :group :event :post]]
       [:label {:class ["flex" "items-center" "gap-2" "cursor-pointer" "font-body"
                        "text-body-sm" "text-on-surface-variant"]}
        [:input {:type "checkbox"
                 :class ["w-4" "h-4" "accent-primary"]
                 :name "types"
                 :value (name t)
                 :data-bind (name t)
                 :data-on:change refetch-inner
                 :checked (type-checked? (:types model) t)}]
        (str/capitalize (name t))])]
    [:div {:class ["flex" "flex-col" "gap-1.5"]}
     [:label {:class ["font-label" "text-label-sm" "uppercase" "text-on-surface-variant"]
              :for "connect-period"}
      "Date range"]
     [:select {:id "connect-period"
               :class (conj field-classes "self-start" "appearance-auto")
               :name "period"
               :data-bind "period"
               :data-on:change refetch-inner}
      (for [[v label] [["all" "All"]
                       ["today" "Today"]
                       ["tomorrow" "Tomorrow"]
                       ["this-week" "This week"]
                       ["this-weekend" "This weekend"]
                       ["next-week" "Next week"]]
            :let [selected? (= (or (:period model) "all") v)]]
        [:option (cond-> {:value v} selected? (assoc :selected true)) label])]]]
   [:div#connect-notice
    (near-me-notice (:near-me-dropped? model))]
   [:div#connect-hits {:class ["mt-8" "flex" "flex-col" "gap-4"]}
    (map hit-card (:hits model))]
   [:div {:data-on-intersect "@get('/connect?patch-mode=append')"}]
   [:p {:class ["mt-4" "font-body" "text-body-sm" "text-text-muted"]}
    [:a {:href "https://db-ip.com/" :target "_blank" :rel "noopener" :class ["hover:text-primary-fixed"]}
     "IP Geolocation by DB-IP"]]])
