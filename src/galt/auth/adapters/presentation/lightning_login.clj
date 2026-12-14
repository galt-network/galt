(ns galt.auth.adapters.presentation.lightning-login
  (:require [galt.core.views.new-layout :as layout]
            [galt.shared.translation :as translation]))

(def ^:private page-classes
  ["flex" "flex-col" "items-center" "justify-center" "gap-6"
   "min-h-[calc(100vh-16rem)]" "py-10" "sm:py-12"])

(def ^:private card-classes
  ["w-full" "max-w-lg" "bg-surface-container-low" "border" "border-border-gold/30"
   "rounded-xl" "p-6" "sm:p-8" "shadow-xl" "flex" "flex-col" "items-center"
   "text-center" "gap-6"])

(def ^:private primary-button-classes
  ["inline-flex" "items-center" "justify-center" "gap-2" "px-4" "py-2.5" "rounded-lg"
   "bg-primary" "hover:text-on-primary-fixed" "hover:bg-primary-fixed" "text-on-primary" "font-label" "text-label-md"
   "uppercase" "transition-colors" "duration-150" "cursor-pointer"
   "focus-visible:outline-none" "focus-visible:ring-2" "focus-visible:ring-primary"])

(def ^:private secondary-button-classes
  ["inline-flex" "items-center" "justify-center" "gap-2" "px-4" "py-2.5" "rounded-lg"
   "bg-surface-container-high" "hover:bg-surface-container-highest"
   "border" "border-border-gold/30" "text-text-primary" "font-label" "text-label-md"
   "uppercase" "transition-colors" "duration-150" "cursor-pointer"
   "focus-visible:outline-none" "focus-visible:ring-2" "focus-visible:ring-primary"])

(defn- title-block
  [t {:keys [link-mode?]}]
  [:div {:class ["flex" "flex-col" "items-center" "gap-2"]}
   [:div {:class ["inline-flex" "items-center" "gap-2" "px-3" "py-1" "rounded-full"
                  "bg-primary-container" "border" "border-border-gold/50" "text-primary-fixed"]}
    (layout/icon ["text-base"] "bolt")
    [:span {:class ["font-label" "text-label-sm" "uppercase"]} "LNURL-auth"]]
   [:h1 {:class ["font-headline" "text-headline-lg" "text-text-primary" "text-balance"]}
    (if link-mode? (t :auth/link-lightning) (t :auth/login-lightning))]
   [:p {:class ["font-body" "text-body-md" "text-on-surface-variant" "text-pretty"]}
    (if link-mode?
      (t :auth/link-lightning-desc)
      (t :auth/scan-lightning-desc))]])

(defn lightning-login
  [{:keys [link-mode? cancel-url challenge-url translator locale]}]
  (let [t (translation/translator-fn translator locale)]
    [:div {:class page-classes}
     [:section {:class card-classes}
      (title-block t {:link-mode? link-mode?})
      [:div {:id "qr-code"
             :class ["w-full"]
             :data-init (str "@get('" challenge-url "')")}]
      [:div {:class ["w-full" "pt-2" "flex" "items-center" "justify-between"
                     "border-t" "border-border-subtle"]}
       [:a {:href cancel-url
            :class ["font-label" "text-label-sm" "uppercase" "text-text-muted"
                    "hover:text-text-primary" "transition-colors" "duration-150"
                    "rounded" "px-2" "py-1"
                    "focus-visible:outline-none" "focus-visible:ring-2" "focus-visible:ring-primary"]}
        (t :auth/cancel)]
       [:button {:type "button"
                 :data-on:click (str "@get('" challenge-url "')")
                 :class ["inline-flex" "items-center" "gap-1.5" "font-label" "text-label-sm"
                         "uppercase" "text-primary-fixed" "hover:underline" "cursor-pointer"
                         "rounded" "px-2" "py-1"
                         "focus-visible:outline-none" "focus-visible:ring-2" "focus-visible:ring-primary"]}
        (layout/icon ["text-sm"] "refresh")
        [:span (t :auth/refresh-qr)]]]]]))

(defn qr-fragment
  [{:keys [stream-action expires-in qr-png lnurl lnurl-text challenge-url translator locale]}]
  (let [t (translation/translator-fn translator locale)]
    [:div {:id "qr-code"
           :data-init stream-action
           :data-signals:remaining expires-in
           :data-signals:feedback ""
           :data-on-interval__duration.1s "$remaining = Math.max(0, $remaining - 1)"
           :class ["w-full" "flex" "flex-col" "items-center" "gap-6"]}
     [:div {:class ["relative" "w-56" "h-56" "sm:w-64" "sm:h-64" "p-4" "bg-white"
                    "rounded-xl" "border" "border-border-gold/40" "shadow-md"
                    "flex" "items-center" "justify-center"]}
      [:img {:src qr-png
             :alt (t :auth/qr-alt)
             :data-show "$remaining > 0"
             :class ["w-full" "h-full" "object-contain"]}]
      [:div {:data-show "$remaining === 0"
             :class ["absolute" "inset-0" "rounded-xl" "bg-canvas-base/90"
                     "flex" "flex-col" "items-center" "justify-center" "p-6" "gap-3"
                     "text-center"]}
       (layout/icon ["text-4xl" "text-status-error"] "timer_off")
       [:p {:class ["font-body" "text-body-md" "text-text-primary"]} (t :auth/qr-expired)]
       [:button {:type "button"
                 :data-on:click (str "@get('" challenge-url "')")
                 :class primary-button-classes}
        (layout/icon ["text-base"] "refresh")
        [:span (t :auth/generate-new-qr)]]]]
     [:p {:class ["font-body" "text-body-sm" "text-text-muted" "max-w-sm" "text-pretty"]}
      (t :auth/open-link-device)]
     [:div {:class ["w-full" "grid" "grid-cols-1" "sm:grid-cols-2" "gap-3"]}
      [:a {:href lnurl
           :class primary-button-classes}
       (layout/icon ["text-lg"] "open_in_new")
       [:span (t :auth/open-in-wallet)]]
      [:button {:type "button"
                :data-on:click (str "navigator.clipboard.writeText('" lnurl "')")
                :class secondary-button-classes}
       (layout/icon ["text-lg" "text-primary-fixed"] "content_copy")
       [:span (t :auth/copy-link)]]]
     [:input {:type "text"
              :readonly true
              :value lnurl-text
              :aria-label "LNURL"
              :class ["w-full" "px-3" "py-2" "rounded" "bg-surface-container-lowest"
                      "border" "border-border-subtle" "font-label" "text-label-sm"
                      "text-text-muted" "truncate"]}]
     [:div {:class ["w-full" "p-4" "rounded-lg" "bg-surface-container"
                    "border" "border-border-subtle" "flex" "items-center"
                    "justify-between" "gap-3" "text-left"]}
      [:div {:class ["flex" "items-center" "gap-3"]}
       [:span {:data-show "$remaining > 0"}
        (layout/icon ["text-xl" "text-primary-fixed"] "schedule")]
       [:span {:data-show "$remaining === 0"}
        (layout/icon ["text-xl" "text-status-error"] "bolt")]
       [:div {:class ["flex" "flex-col"]}
        [:span {:data-show "$remaining > 0"
                :class ["font-label" "text-label-sm" "text-text-primary"]}
         (t :auth/waiting-for-scan)]
        [:span {:data-show "$remaining === 0"
                :class ["font-label" "text-label-sm" "text-status-error"]}
         (t :auth/qr-expired)]
        [:span {:data-show "$feedback !== ''"
                :class ["font-label" "text-label-sm" "text-status-error"]
                :data-text "$feedback"}]
        [:span {:class ["font-body" "text-body-sm" "text-text-muted"]}
         (t :auth/compatible-wallets)]]]
      [:span {:class ["font-label" "text-label-sm" "text-primary-fixed" "tabular-nums"]
              :data-text "String(Math.floor($remaining / 60)).padStart(2, '0') + ':' + String($remaining % 60).padStart(2, '0')"}
       "01:00"]]]))
