(ns galt.connections.adapters.presentation.connection-requests
  (:require
   [galt.core.views.datastar-helpers :refer [js-literal]]
   [galt.core.views.new-layout :as layout]
   [galt.shared.translation :as translation]))

(def ^:private section-classes
  ["rounded-xl" "bg-surface-container-low" "border" "border-border" "p-5"
   "sm:p-8" "space-y-4" "min-w-0"])

(def ^:private header-classes
  ["flex" "flex-wrap" "items-center" "justify-between" "gap-3"])

(def ^:private heading-group-classes
  ["flex" "items-center" "gap-2.5"])

(def ^:private heading-classes
  ["font-headline" "text-headline-sm" "text-text-primary"])

(def ^:private badge-classes
  ["inline-flex" "items-center" "justify-center" "px-2.5" "py-0.5"
   "rounded-full" "bg-primary-container" "border" "border-border-gold"
   "text-on-primary-container" "font-label" "text-label-xs" "uppercase"
   "tracking-wider" "tabular-nums"])

(def ^:private bulk-actions-classes
  ["flex" "flex-wrap" "items-center" "gap-2"])

(def ^:private bulk-button-classes
  ["inline-flex" "items-center" "justify-center" "gap-1.5" "px-3" "py-1.5"
   "min-h-[34px]" "rounded-lg" "bg-surface-container"
   "hover:bg-surface-container-high" "border" "border-border-subtle"
   "text-text-muted" "hover:text-text-primary" "font-label" "text-label-xs"
   "uppercase" "tracking-wider" "transition-colors" "cursor-pointer"
   "whitespace-nowrap"])

(def ^:private accept-all-button-classes
  ["inline-flex" "items-center" "justify-center" "gap-1.5" "px-3" "py-1.5"
   "min-h-[34px]" "rounded-lg" "bg-surface-container"
   "hover:bg-surface-container-high" "border" "border-border-gold"
   "text-primary-fixed" "font-label" "text-label-xs" "uppercase"
   "tracking-wider" "transition-colors" "cursor-pointer" "whitespace-nowrap"])

(def ^:private list-classes
  ["space-y-3"])

(def ^:private row-classes
  ["p-4" "rounded-lg" "bg-surface-container" "border" "border-border-subtle"
   "flex" "flex-col" "sm:flex-row" "sm:items-start" "justify-between" "gap-4"])

(def ^:private row-main-classes
  ["flex" "items-start" "gap-3.5" "min-w-0"])

(def ^:private row-avatar-classes
  ["w-11" "h-11" "rounded-full" "object-cover" "border" "border-border-gold"
   "shrink-0" "mt-0.5"])

(def ^:private row-meta-classes
  ["flex" "flex-wrap" "items-center" "gap-x-2.5" "gap-y-0.5"])

(def ^:private name-link-classes
  ["font-body" "text-body-sm" "font-semibold" "text-text-primary"
   "hover:text-primary-fixed" "transition-colors"])

(def ^:private handle-classes
  ["font-label" "text-label-xs" "text-secondary"])

(def ^:private time-classes
  ["font-label" "text-label-xs" "text-text-muted"])

(def ^:private note-classes
  ["font-body" "text-body-sm" "text-on-surface-variant" "text-pretty"
   "leading-relaxed"])

(def ^:private row-actions-classes
  ["flex" "items-center" "gap-2" "shrink-0" "sm:self-center"])

(def ^:private decline-button-classes
  ["inline-flex" "items-center" "justify-center" "gap-1.5" "px-3.5" "py-1.5"
   "min-h-[36px]" "rounded-lg" "bg-surface-container-lowest"
   "hover:bg-surface-container-high" "border" "border-border-subtle"
   "text-text-muted" "hover:text-text-primary" "font-label" "text-label-xs"
   "uppercase" "tracking-wider" "transition-colors" "cursor-pointer"
   "whitespace-nowrap"])

(def ^:private accept-button-classes
  ["inline-flex" "items-center" "justify-center" "gap-1.5" "px-3.5" "py-1.5"
   "min-h-[36px]" "rounded-lg" "bg-primary" "hover:bg-primary-fixed"
   "text-on-primary" "font-label" "text-label-xs" "uppercase"
   "tracking-wider" "transition-colors" "cursor-pointer" "whitespace-nowrap"])

(def ^:private empty-base-classes
  ["py-6" "text-center" "font-body" "text-body-sm" "text-text-muted"])

(def ^:private sentinel-classes
  ["pt-1" "flex" "flex-col" "items-center" "justify-center" "gap-2"])

(def ^:private summary-classes
  ["font-label" "text-label-xs" "text-text-muted"])

(def ^:private load-more-classes
  ["hidden" "px-4" "py-1.5" "rounded-lg" "bg-surface-container"
   "hover:bg-surface-container-high" "border" "border-border-subtle"
   "font-label" "text-label-xs" "uppercase" "tracking-wider" "text-secondary"
   "hover:text-primary-fixed" "transition-colors" "cursor-pointer"])

(defn- bulk-actions
  [t {:keys [empty? accept-all-url deny-all-url]}]
  [:div {:id "connection-requests-bulk-actions"
         :class (if empty? ["hidden"] bulk-actions-classes)}
   [:button {:type "button"
             :class bulk-button-classes
             :data-on:click (str "@post('" deny-all-url "')")}
    [:span (t :connections/deny-all)]]
   [:button {:type "button"
             :class accept-all-button-classes
             :data-on:click (str "@post('" accept-all-url "')")}
    (layout/icon ["text-[15px]"] "done_all")
    [:span (t :connections/accept-all)]]])

(defn request-row
  "One pending incoming Connection request. Display text is Hiccup-escaped."
  [{:keys [requester-id name handle-label href avatar-url note time-label
           accept-url decline-url translator locale]}]
  (let [t (translation/translator-fn translator locale)]
    [:div {:id (str "connection-request-" requester-id)
           :class row-classes}
     [:div {:class row-main-classes}
      [:img {:src avatar-url :alt "" :class row-avatar-classes}]
      [:div {:class ["min-w-0" "space-y-1.5"]}
       [:div {:class row-meta-classes}
        [:a {:href href :class name-link-classes} name]
        (when handle-label
          [:span {:class handle-classes} handle-label])
        (when time-label
          [:span {:class time-classes} time-label])]
       (when note
         [:p {:class note-classes} note])]]
     [:div {:class row-actions-classes}
      [:button {:type "button"
                :class decline-button-classes
                :data-on:click (str "@post('" decline-url "')")}
       (t :connections/decline)]
      [:button {:type "button"
                :class accept-button-classes
                :data-on:click (str "@post('" accept-url "')")}
       (layout/icon ["text-[15px]"] "check")
       [:span (t :connections/accept)]]]]))

(defn section
  "The complete own-Profile Connection requests card. Returns nil when the
  section must stay hidden on initial load (zero pending requests)."
  [{:keys [visible? total empty? summary next-offset exhausted? requests-url
           requests translator locale]
    :as model}]
  (when visible?
    (let [t (translation/translator-fn translator locale)]
      [:section {:id "connection-requests-section"
                 :class section-classes
                 :data-signals (js-literal {:connection-requests-offset (or next-offset 0)
                                            :connection-requests-exhausted (boolean exhausted?)})}
       [:div {:class header-classes}
        [:div {:class heading-group-classes}
         [:h2 {:class heading-classes} (t :connections/requests-title)]
         [:span {:id "connection-requests-count" :class badge-classes}
          (str (or total 0))]]
        (bulk-actions t model)]
       [:div {:id "connection-requests-list"
              :class list-classes
              :style "overflow-anchor: none;"}
        (map request-row requests)]
       [:div {:id "connection-requests-empty"
              :class (if empty?
                       empty-base-classes
                       (into ["hidden"] empty-base-classes))}
        (t :connections/no-pending-requests)]
       [:div (cond-> {:id "connection-requests-sentinel"
                      :class sentinel-classes}
               (and (pos? (or next-offset 0)) (not exhausted?))
               (assoc :data-on-intersect
                      (str "$connectionRequestsOffset > 0 && "
                           "!$connectionRequestsExhausted && "
                           "@get('" requests-url "?patch-mode=append')")))
        [:span {:id "connection-requests-summary" :class summary-classes}
         summary]
        (when-not exhausted?
          [:button {:type "button"
                    :id "connection-requests-load-more"
                    :class load-more-classes
                    :data-on:click
                    (str "$connectionRequestsOffset > 0 && "
                         "!$connectionRequestsExhausted && "
                         "@get('" requests-url "?patch-mode=append')")}
           (t :connections/load-more)])]])))
