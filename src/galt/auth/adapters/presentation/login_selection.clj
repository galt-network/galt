(ns galt.auth.adapters.presentation.login-selection
  (:require [galt.core.views.new-layout :as layout]
            [galt.shared.translation :as translation]))

(def ^:private page-classes
  ["flex" "flex-col" "items-center" "justify-center" "gap-6"
   "min-h-[calc(100vh-16rem)]" "py-10" "sm:py-16"])

(def ^:private card-classes
  ["w-full" "max-w-xl" "bg-surface-container-low" "border" "border-border-gold/30"
   "rounded-xl" "p-6" "sm:p-10" "shadow-xl"])

(def ^:private focus-classes
  ["focus-visible:outline-none" "focus-visible:ring-2" "focus-visible:ring-primary"])

(def ^:private method-card-classes
  (into ["group" "flex" "items-center" "justify-between" "gap-4" "p-5" "rounded-xl"
         "bg-surface-container" "border" "border-border-gold/40" "hover:border-primary"
         "transition-colors" "duration-150"]
        focus-classes))

(def ^:private icon-box-classes
  ["w-12" "h-12" "shrink-0" "rounded-lg" "bg-primary-container" "border"
   "border-border-gold/50" "flex" "items-center" "justify-center" "text-primary-fixed"])

(defn- method-card
  [{:keys [href icon-name title description]}]
  [:a {:href href
       :class method-card-classes}
   [:div {:class ["flex" "items-center" "gap-4" "min-w-0" "flex-1"]}
    [:div {:class icon-box-classes}
     (layout/icon ["text-2xl"] icon-name)]
    [:div {:class ["flex" "flex-col" "gap-1" "min-w-0"]}
     [:span {:class ["font-headline" "text-headline-sm" "text-text-primary"
                     "group-hover:text-primary-fixed" "transition-colors" "duration-150"]}
      title]
     [:span {:class ["font-body" "text-body-sm" "text-on-surface-variant"]}
      description]]]
   (layout/icon ["text-xl" "text-text-muted" "group-hover:text-primary-fixed"
                 "transition-transform" "duration-150" "group-hover:translate-x-0.5" "shrink-0"]
                "arrow_forward")])

(defn login-selection
  [{:keys [translator locale]}]
  (let [t (translation/translator-fn translator locale)]
    [:div {:class page-classes}
     [:section {:class card-classes}
      [:div {:class ["flex" "flex-col" "gap-2" "mb-8"]}
       [:span {:class ["font-label" "text-label-sm" "uppercase" "text-primary-fixed"]}
        (t :auth/sovereign-auth)]
       [:h1 {:class ["font-headline" "text-headline-lg" "text-text-primary" "text-balance"]}
        (t :auth/login)]
       [:p {:class ["font-body" "text-body-md" "text-on-surface-variant" "text-pretty"]}
        (t :auth/login-subtitle)]]
      [:div {:class ["grid" "grid-cols-1" "gap-4"]}
       (method-card {:href "/login/lightning"
                     :icon-name "bolt"
                     :title (t :auth/login-lightning)
                     :description (t :auth/login-lightning-desc)})
       (method-card {:href "/login/nostr"
                     :icon-name "key"
                     :title (t :auth/login-nostr)
                     :description (t :auth/login-nostr-desc)})]
      [:div {:class ["mt-6" "pt-6" "border-t" "border-border-subtle"
                     "flex" "flex-col" "items-center" "gap-4" "text-center"]}
       [:a {:href "/"
            :class (into ["font-label" "text-label-md" "uppercase" "text-text-muted"
                          "hover:text-primary-fixed" "transition-colors" "duration-150"
                          "rounded" "px-2" "py-1"]
                         focus-classes)}
        (t :auth/continue-without-account)]
       [:p {:class ["font-body" "text-body-sm" "text-text-muted" "text-pretty"]}
        (t :auth/no-password-required)]]]
     [:div {:class ["w-full" "max-w-xl" "flex" "flex-col" "sm:flex-row" "items-center"
                    "justify-between" "gap-2" "text-center" "sm:text-left"]}
      [:span {:class ["font-label" "text-label-sm" "uppercase" "text-text-muted"]}
       (t :auth/footer-brand)]
      [:span {:class ["font-body" "text-body-sm" "text-text-muted"]}
       (t :auth/footer-compat)]]]))
