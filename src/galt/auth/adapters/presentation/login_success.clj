(ns galt.auth.adapters.presentation.login-success
  (:require [galt.core.views.new-layout :as layout]))

(def ^:private page-classes
  ["flex" "flex-col" "items-center" "justify-center" "gap-6"
   "min-h-[calc(100vh-16rem)]" "py-10" "sm:py-16"])

(def ^:private card-classes
  ["w-full" "max-w-md" "bg-surface-container-low" "border" "border-border-gold/30"
   "rounded-xl" "p-6" "sm:p-10" "shadow-xl" "flex" "flex-col" "items-center"
   "text-center" "gap-6"])

(defn login-success
  [{:keys [method-label key-label continue-url profile-url redirect-ms]}]
  [:div {:class page-classes
         :data-signals:left (quot redirect-ms 1000)
         :data-on:interval__duration.1000ms "$left = Math.max(0, $left - 1)"
         :data-on:load (str "setTimeout(() => { window.location.href = "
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
     [:h1 {:class ["font-headline-lg" "text-headline-lg" "text-text-primary"]}
      "Logged in"]
     [:p {:class ["font-body-md" "text-body-md" "text-on-surface-variant" "text-pretty"]}
      "Your cryptographic session is active."]]
    [:div {:class ["inline-flex" "items-center" "gap-2" "px-3.5" "py-1.5"
                   "rounded-full" "bg-surface-container" "border"
                   "border-border-gold/30"]}
     (layout/icon ["text-base" "text-primary-fixed"]
                  (if (= method-label "Lightning") "bolt" "key"))
     [:span {:class ["font-label-sm" "text-label-sm" "text-text-primary"]}
      method-label]
     [:span {:class ["font-label-sm" "text-label-sm" "text-on-surface-variant"]}
      key-label]]
    [:div {:class ["w-full" "flex" "flex-col" "gap-2"]}
     [:div {:class ["w-full" "h-1.5" "rounded-full" "bg-surface-container-highest"
                    "overflow-hidden"]}
      [:div {:class ["h-full" "bg-primary" "rounded-full" "transition-all" "duration-300"]
             :data-style (str "'width:' + (100 * $left / " (quot redirect-ms 1000)
                              ") + '%'")}]]
     [:span {:class ["font-label-sm" "text-label-sm" "uppercase" "text-text-muted"
                     "tabular-nums"]
             :aria-live "polite"
             :data-text "'Redirecting in ' + $left + 's...'"}
      (str "Redirecting in " (quot redirect-ms 1000) "s...")]]
    [:div {:class ["w-full" "flex" "flex-col" "gap-3" "pt-2"]}
     [:a {:href continue-url
          :class ["w-full" "inline-flex" "items-center" "justify-center" "gap-2"
                  "px-5" "py-3" "rounded-lg" "bg-primary" "hover:bg-primary-fixed"
                  "text-on-primary" "font-label-md" "text-label-md" "uppercase"
                  "transition-colors" "duration-150"
                  "focus-visible:outline-none" "focus-visible:ring-2"
                  "focus-visible:ring-primary"]}
      [:span "Continue"]
      (layout/icon ["text-lg"] "arrow_forward")]
     [:a {:href profile-url
          :class ["font-body-sm" "text-body-sm" "text-text-muted"
                  "hover:text-primary-fixed" "transition-colors" "duration-150"
                  "py-1" "rounded"
                  "focus-visible:outline-none" "focus-visible:ring-2"
                  "focus-visible:ring-primary"]}
      "Add display name & profile"]]]
   [:span {:class ["font-label-sm" "text-label-sm" "uppercase" "text-text-muted"]}
    "End-to-end key verified · No password stored"]])
