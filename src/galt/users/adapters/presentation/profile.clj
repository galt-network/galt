(ns galt.users.adapters.presentation.profile
  (:require
   [clojure.string :as str]
   [galt.connections.adapters.presentation :as connections-presentation]
   [galt.connections.adapters.presentation.connection-requests :as connection-requests]
   [galt.core.adapters.presentation-helpers :refer [render-safe-markdown]]
   [galt.core.views.new-layout :as layout]
   [galt.shared.translation :as translation]
   [galt.users.adapters.presentation.connections :as connections]))

(def ^:private page-classes
  ["max-w-4xl" "mx-auto" "px-4" "sm:px-6" "lg:px-8" "pt-4" "pb-6" "md:py-6"
   "space-y-6"])

(def ^:private banner-classes
  ["rounded-xl" "bg-surface-container-low" "border" "border-border" "p-5" "sm:p-8"])

(def ^:private avatar-classes
  ["w-32" "h-32" "sm:w-36" "sm:h-36" "rounded-full" "object-cover"
   "border-2" "border-border-gold" "shrink-0" "mx-auto" "sm:mx-0"])

(def ^:private admin-pill-classes
  ["inline-flex" "items-center" "gap-1" "px-2.5" "py-0.5" "rounded-full"
   "bg-primary-container" "border" "border-border-gold" "text-on-primary-container"
   "font-label" "text-label-xs" "uppercase" "tracking-wider"])

(def ^:private card-classes
  ["rounded-xl" "bg-surface-container-low" "border" "border-border" "p-5"
   "sm:p-8" "space-y-4" "min-w-0"])

(def ^:private edit-action-classes
  ["inline-flex" "items-center" "justify-center" "gap-2" "px-4" "py-2.5"
   "min-h-[44px]" "rounded-lg" "bg-primary" "hover:bg-primary-fixed"
   "text-on-primary" "font-label" "text-label-sm" "uppercase" "tracking-wider"
   "transition-colors" "shrink-0" "w-full" "sm:w-auto"])

(defn- banner-action
  [{:keys [is-owner? edit-href banner translator locale]}]
  (let [t (translation/translator-fn translator locale)]
    (cond
      is-owner?
      [:a {:href edit-href :class edit-action-classes}
       (layout/icon ["text-[16px]"] "edit")
       [:span (t :users/edit-profile)]]

      (:state banner)
      (connections-presentation/connection-action banner)

      :else nil)))

(defn- identity-banner
  [{:keys [user location-label banner] :as model}]
  [:section {:class banner-classes}
   [:div {:class ["flex" "flex-col" "sm:flex-row" "sm:items-center"
                  "justify-between" "gap-5"]}
    [:div {:class ["flex" "flex-col" "sm:flex-row" "sm:items-center" "gap-5"]}
     [:img {:src (:avatar-url user)
            :alt (:name user)
            :class avatar-classes}]
     [:div {:class ["space-y-2"]}
      [:div {:class ["flex" "flex-wrap" "items-center" "gap-2.5"]}
       [:h1 {:class ["font-headline" "text-headline-md" "sm:text-headline-lg"
                     "text-text-primary"]}
        (:name user)]
       (when (:admin? user)
         [:span {:class admin-pill-classes} "Admin"])]
      [:div {:class ["flex" "flex-wrap" "items-center" "gap-x-4" "gap-y-1"
                     "font-label" "text-label-sm" "text-secondary"]}
       (when (:handle-label user)
         [:span (:handle-label user)])
       (when-not (str/blank? location-label)
         [:span {:class ["text-on-surface-variant" "inline-flex" "items-center" "gap-1"]}
          (layout/icon ["text-[16px]" "text-primary-fixed"] "location_on")
          [:span location-label]])]]]
    (banner-action model)]])

(defn- about-section
  [t description]
  (when-not (str/blank? description)
    [:section {:class card-classes}
     [:h2 {:class ["font-headline" "text-headline-sm" "text-text-primary"]}
      (t :users/about)]
     [:div {:class ["profile-about" "space-y-3" "font-body" "text-body-md"
                    "text-on-surface-variant" "text-pretty"]}
      (render-safe-markdown description)]]))

(defn present
  "The Profile View: Identity Banner, Markdown About, the own-Profile
  Connection requests queue and the Connections card."
  [{:keys [user location-label banner description connections connection-requests
           translator locale]
    :as model}]
  (let [t (translation/translator-fn translator locale)]
    [:div {:class page-classes}
     (identity-banner model)
     (about-section t description)
     (connection-requests/section connection-requests)
     (connections/section connections)
     (connections-presentation/connect-modal {:banner banner
                                              :user user
                                              :location-label location-label
                                              :translator translator
                                              :locale locale})]))

(defn present-error
  "A Tailwind error page for a malformed (400) or missing (404) Profile."
  ([status message] (present-error status message nil nil))
  ([status message translator locale]
   (let [t (translation/translator-fn translator locale)]
     [:div {:class ["max-w-4xl" "mx-auto" "px-4" "sm:px-6" "lg:px-8" "py-16"]}
      [:section {:class ["rounded-xl" "bg-surface-container-low" "border"
                         "border-border" "p-8" "space-y-4"]}
       [:p {:class ["font-label" "text-label-sm" "uppercase" "tracking-wider"
                    "text-text-muted"]}
        (t :users/error-status status)]
       [:h1 {:class ["font-headline" "text-headline-lg" "text-text-primary"]}
        message]
       [:a {:href "/"
            :class ["inline-flex" "items-center" "gap-2" "text-secondary"
                    "hover:text-primary-fixed" "transition-colors"
                    "font-label" "text-label-sm" "uppercase" "tracking-wider"]}
        (layout/icon ["text-[16px]"] "arrow_back")
        [:span (t :users/back-to-connect)]]]])))
