(ns galt.auth.adapters.presentation.linked-identities
  (:require [galt.core.views.new-layout :as layout]))

(def ^:private card-classes
  ["bg-surface-container-low" "border" "border-border-gold/30" "rounded-xl"
   "p-5" "sm:p-6" "flex" "flex-col" "sm:flex-row" "sm:items-center"
   "justify-between" "gap-4"])

(def ^:private icon-box-classes
  ["w-12" "h-12" "shrink-0" "rounded-lg" "bg-primary-container" "border"
   "border-border-gold/50" "flex" "items-center" "justify-center" "text-primary-fixed"])

(def ^:private linked-badge-classes
  ["px-2.5" "py-0.5" "rounded-full" "bg-primary-container" "border"
   "border-border-gold/40" "font-label-sm" "text-label-sm" "uppercase"
   "text-primary-fixed"])

(def ^:private unlinked-badge-classes
  ["px-2.5" "py-0.5" "rounded-full" "bg-surface-container" "border"
   "border-border-subtle" "font-label-sm" "text-label-sm" "uppercase"
   "text-text-muted"])

(def ^:private unlink-button-classes
  ["px-4" "py-2" "rounded-lg" "bg-surface-container-lowest"
   "hover:bg-surface-container" "border" "border-status-error/40"
   "font-label-sm" "text-label-sm" "uppercase" "text-status-error"
   "transition-colors" "duration-150" "cursor-pointer"
   "focus-visible:outline-none" "focus-visible:ring-2" "focus-visible:ring-primary"])

(def ^:private link-button-classes
  ["px-4" "py-2" "rounded-lg" "bg-primary" "hover:bg-primary-fixed"
   "text-on-primary" "font-label-sm" "text-label-sm" "uppercase"
   "transition-colors" "duration-150"
   "focus-visible:outline-none" "focus-visible:ring-2" "focus-visible:ring-primary"])

(def ^:private dialog-classes
  ["m-auto" "w-full" "max-w-md" "rounded-xl" "border" "border-border-gold/40"
   "bg-surface-container-low" "p-6" "text-text-primary" "shadow-2xl"
   "backdrop:bg-canvas-base/80"])

(defn- unlink-modal
  [{:keys [method unlink-url]}]
  [:dialog {:id (str "unlink-" method "-modal")
            :aria-labelledby (str "unlink-" method "-title")
            :class dialog-classes}
   [:div {:class ["flex" "flex-col" "gap-4"]}
    [:h2 {:id (str "unlink-" method "-title")
          :class ["font-headline-md" "text-headline-md" "text-text-primary"]}
     "Unlink identity?"]
    [:p {:class ["font-body-sm" "text-body-sm" "text-on-surface-variant" "text-pretty"]}
     "You will no longer be able to log in with this method until you link it again. Your account data and progress remain intact."]
    [:div {:class ["flex" "items-center" "justify-end" "gap-3" "pt-2"]}
     [:button {:type "button"
               :data-on:click (str "document.getElementById('unlink-" method "-modal').close()")
               :class ["px-4" "py-2" "rounded-lg" "bg-surface-container-high"
                       "hover:bg-surface-container-highest" "border"
                       "border-border-gold/30" "font-label-sm" "text-label-sm"
                       "uppercase" "text-text-primary" "cursor-pointer"]}
      "Cancel"]
     [:button {:type "button"
               :data-on:click (str "@post('" unlink-url "')")
               :class ["px-4" "py-2" "rounded-lg" "bg-status-error" "text-white"
                       "font-label-sm" "text-label-sm" "uppercase" "cursor-pointer"]}
      "Confirm Unlink"]]]])

(defn- identity-card
  [{:keys [method title icon-name description identity]}]
  (let [{:keys [linked? key-label last-used link-url unlink-url]} identity]
    [:section {:id (str method "-card")
               :class card-classes}
     [:div {:class ["flex" "items-start" "sm:items-center" "gap-4"
                    "min-w-0" "flex-1"]}
      [:div {:class icon-box-classes}
       (layout/icon ["text-2xl"] icon-name)]
      [:div {:class ["flex" "flex-col" "gap-1" "min-w-0"]}
       [:div {:class ["flex" "flex-wrap" "items-center" "gap-2"]}
        [:h2 {:class ["font-headline-sm" "text-headline-sm" "text-text-primary"]}
         title]
        [:span {:class (if linked? linked-badge-classes unlinked-badge-classes)}
         (if linked? "Linked" "Not linked")]]
       (when linked?
         [:p {:class ["font-label-sm" "text-label-sm" "text-on-surface-variant"
                      "tabular-nums"]}
          "Key: " key-label])
       (when linked?
         [:p {:class ["font-body-sm" "text-body-sm" "text-text-muted" "tabular-nums"]}
          "Last used " last-used])]]
     [:div {:class ["flex" "items-center" "gap-3" "self-end" "sm:self-center" "shrink-0"]}
      (if linked?
        [:button {:type "button"
                  :data-on:click (str "document.getElementById('unlink-" method "-modal').showModal()")
                  :class unlink-button-classes}
         "Unlink"]
        [:a {:href link-url
             :class link-button-classes}
         description])]
     (when linked?
       (unlink-modal {:method method :unlink-url unlink-url}))]))

(defn linked-identities
  [{:keys [error lightning nostr]}]
  [:div {:class ["max-w-4xl" "mx-auto" "flex" "flex-col" "gap-8"]}
   [:div {:class ["flex" "flex-col" "gap-2"]}
    [:nav {:aria-label "Breadcrumb"
           :class ["flex" "items-center" "gap-2" "text-text-muted"]}
     [:span {:class ["font-label-sm" "text-label-sm" "uppercase"]} "Settings"]
     (layout/icon ["text-sm"] "chevron_right")
     [:span {:class ["font-label-sm" "text-label-sm" "uppercase" "text-primary-fixed"]
             :aria-current "page"}
      "Linked Identities"]]
    [:h1 {:class ["font-headline-lg" "text-headline-lg" "text-text-primary" "text-balance"]}
     "Linked Identities"]
    [:p {:class ["font-body-md" "text-body-md" "text-on-surface-variant" "max-w-2xl" "text-pretty"]}
     "Linking both methods keeps the same account. You can sign in with either your Lightning wallet or Nostr key without losing your curriculum progress."]]
   (when error
     [:div {:role "alert"
            :class ["p-4" "rounded-lg" "bg-surface-container" "border"
                    "border-status-error/40" "flex" "items-start" "gap-3"]}
      (layout/icon ["text-xl" "text-status-error" "mt-0.5"] "error")
      [:p {:class ["font-body-sm" "text-body-sm" "text-status-error"]} error]])
   [:div {:class ["grid" "grid-cols-1" "gap-4"]}
    (identity-card {:method "lightning"
                    :title "Lightning (LNURL-auth)"
                    :icon-name "bolt"
                    :description "Link Lightning"
                    :identity lightning})
    (identity-card {:method "nostr"
                    :title "Nostr Public Key"
                    :icon-name "key"
                    :description "Link Nostr"
                    :identity nostr})]
   [:div {:class ["p-5" "rounded-xl" "bg-surface-container" "border"
                  "border-border-subtle" "flex" "items-start" "gap-3"]}
    (layout/icon ["text-xl" "text-primary-fixed" "mt-0.5"] "shield")
    [:div {:class ["flex" "flex-col" "gap-1"]}
     [:span {:class ["font-label-sm" "text-label-sm" "uppercase" "text-text-primary"]}
      "Unified Sovereign Account"]
     [:p {:class ["font-body-sm" "text-body-sm" "text-on-surface-variant" "text-pretty"]}
      "Keep at least one identity linked at all times. If you unlink a method, you can re-link it or another key whenever you are signed in."]]]])
