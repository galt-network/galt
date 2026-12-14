(ns galt.auth.adapters.presentation.login-success
  (:require [galt.core.views.new-layout :as layout]
            [galt.shared.translation :as translation]))

(def ^:private page-classes
  ["flex" "flex-col" "items-center" "justify-center" "gap-6"
   "min-h-[calc(100vh-16rem)]" "py-10" "sm:py-16"])

(def ^:private card-classes
  ["w-full" "max-w-md" "bg-surface-container-low" "border" "border-border-gold/30"
   "rounded-xl" "p-6" "sm:p-10" "shadow-xl" "flex" "flex-col" "items-center"
   "text-center" "gap-6"])

(defn login-success
  [{:keys [method-label key-label continue-url profile-url redirect-ms translator locale]}]
  (let [t (translation/translator-fn translator locale)
        redirect-prefix (pr-str (t :auth/redirecting-in))]
    [:div {:class page-classes
           :data-signals:left (quot redirect-ms 1000)
           :data-on-interval__duration.1s "$left = Math.max(0, $left - 1)"
           :data-init (str "setTimeout(() => { window.location.href = "
                           (pr-str continue-url)
                           " }, " redirect-ms ")")}
     [:section {:class card-classes}
      [:div {:class ["w-16" "h-16" "rounded-full" "bg-primary-container" "border"
                     "border-border-gold/50" "flex" "items-center" "justify-center"
                     "text-primary-fixed"]}
       [:span {:class ["material-symbols-outlined" "text-4xl"]
               :style "font-variation-settings: 'FILL' 1"}
        "check_circle"]]
      [:div {:class ["flex" "flex-col" "items-center" "gap-2"]}
       [:h1 {:class ["font-headline" "text-headline-lg" "text-text-primary"]}
        (t :auth/logged-in)]
       [:p {:class ["font-body" "text-body-md" "text-on-surface-variant" "text-pretty"]}
        (t :auth/session-active)]]
      [:div {:class ["inline-flex" "items-center" "gap-2" "px-3.5" "py-1.5"
                     "rounded-full" "bg-surface-container" "border"
                     "border-border-gold/30"]}
       (layout/icon ["text-base" "text-primary-fixed"]
                    (if (= method-label "Lightning") "bolt" "key"))
       [:span {:class ["font-label" "text-label-sm" "text-text-primary"]}
        method-label]
       [:span {:class ["font-label" "text-label-sm" "text-on-surface-variant"]}
        key-label]]
      [:div {:class ["w-full" "flex" "flex-col" "gap-2"]}
       [:div {:class ["w-full" "h-1.5" "rounded-full" "bg-surface-container-highest"
                      "overflow-hidden"]}
        [:div {:class ["h-full" "w-full" "bg-primary" "rounded-full" "progress-drain"]
               :style (str "animation-duration: " redirect-ms "ms")}]]
       [:span {:class ["font-label" "text-label-sm" "uppercase" "text-text-muted"
                       "tabular-nums"]
               :aria-live "polite"
               :data-text (str redirect-prefix " + $left + 's...'")}
        (str (t :auth/redirecting-in) (quot redirect-ms 1000) "s...")]]
      [:div {:class ["w-full" "flex" "flex-col" "gap-3" "pt-2"]}
       [:a {:href continue-url
            :class ["w-full" "inline-flex" "items-center" "justify-center" "gap-2"
                    "px-5" "py-3" "rounded-lg" "bg-primary" "hover:text-on-primary-fixed" "hover:bg-primary-fixed"
                    "text-on-primary" "font-label" "text-label-md" "uppercase"
                    "transition-colors" "duration-150"
                    "focus-visible:outline-none" "focus-visible:ring-2"
                    "focus-visible:ring-primary"]}
        [:span (t :auth/continue)]
        (layout/icon ["text-lg"] "arrow_forward")]
       [:a {:href profile-url
            :class ["font-body" "text-body-sm" "text-text-muted"
                    "hover:text-primary-fixed" "transition-colors" "duration-150"
                    "py-1" "rounded"
                    "focus-visible:outline-none" "focus-visible:ring-2"
                    "focus-visible:ring-primary"]}
        (t :auth/add-profile)]]]
     [:span {:class ["font-label" "text-label-sm" "uppercase" "text-text-muted"]}
      (t :auth/key-verified-footer)]]))
