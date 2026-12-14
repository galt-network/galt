(ns galt.auth.adapters.presentation.linked-identities
  (:require [galt.core.views.new-layout :as layout]
            [galt.shared.translation :as translation]))

(def ^:private card-classes
  ["bg-surface-container-low" "border" "border-border-gold/30" "rounded-xl"
   "p-5" "sm:p-6" "flex" "flex-col" "sm:flex-row" "sm:items-center"
   "justify-between" "gap-4"])

(def ^:private icon-box-classes
  ["w-12" "h-12" "shrink-0" "rounded-lg" "bg-primary-container" "border"
   "border-border-gold/50" "flex" "items-center" "justify-center" "text-primary-fixed"])

(def ^:private linked-badge-classes
  ["px-2.5" "py-0.5" "rounded-full" "bg-primary-container" "border"
   "border-border-gold/40" "font-label" "text-label-sm" "uppercase"
   "text-primary-fixed"])

(def ^:private unlinked-badge-classes
  ["px-2.5" "py-0.5" "rounded-full" "bg-surface-container" "border"
   "border-border-subtle" "font-label" "text-label-sm" "uppercase"
   "text-text-muted"])

(def ^:private unlink-button-classes
  ["px-4" "py-2" "rounded-lg" "bg-surface-container-lowest"
   "hover:bg-surface-container" "border" "border-status-error/40"
   "font-label" "text-label-sm" "uppercase" "text-status-error"
   "transition-colors" "duration-150" "cursor-pointer"
   "focus-visible:outline-none" "focus-visible:ring-2" "focus-visible:ring-primary"])

(def ^:private link-button-classes
  ["px-4" "py-2" "rounded-lg" "bg-primary" "hover:text-on-primary-fixed" "hover:bg-primary-fixed"
   "text-on-primary" "font-label" "text-label-sm" "uppercase"
   "transition-colors" "duration-150"
   "focus-visible:outline-none" "focus-visible:ring-2" "focus-visible:ring-primary"])

(def ^:private dialog-classes
  ["m-auto" "w-full" "max-w-md" "rounded-xl" "border" "border-border-gold/40"
   "bg-surface-container-low" "p-6" "text-text-primary" "shadow-2xl"
   "backdrop:bg-canvas-base/80"])

(defn- unlink-modal
  [t {:keys [method unlink-url]}]
  [:dialog {:id (str "unlink-" method "-modal")
            :aria-labelledby (str "unlink-" method "-title")
            :class dialog-classes}
   [:div {:class ["flex" "flex-col" "gap-4"]}
    [:h2 {:id (str "unlink-" method "-title")
          :class ["font-headline" "text-headline-md" "text-text-primary"]}
     (t :auth/unlink-modal-title)]
    [:p {:class ["font-body" "text-body-sm" "text-on-surface-variant" "text-pretty"]}
     (t :auth/unlink-modal-body)]
    [:div {:class ["flex" "items-center" "justify-end" "gap-3" "pt-2"]}
     [:button {:type "button"
               :data-on:click (str "document.getElementById('unlink-" method "-modal').close()")
               :class ["px-4" "py-2" "rounded-lg" "bg-surface-container-high"
                       "hover:bg-surface-container-highest" "border"
                       "border-border-gold/30" "font-label" "text-label-sm"
                       "uppercase" "text-text-primary" "cursor-pointer"]}
      (t :auth/cancel)]
     [:button {:type "button"
               :data-on:click (str "@post('" unlink-url "')")
               :class ["px-4" "py-2" "rounded-lg" "bg-status-error" "text-white"
                       "font-label" "text-label-sm" "uppercase" "cursor-pointer"]}
      (t :auth/confirm-unlink)]]]])

(defn- identity-card
  [t {:keys [method title icon-name description identity]}]
  (let [{:keys [linked? key-label last-used link-url unlink-url]} identity]
    [:section {:id (str method "-card")
               :class card-classes}
     [:div {:class ["flex" "items-start" "sm:items-center" "gap-4"
                    "min-w-0" "flex-1"]}
      [:div {:class icon-box-classes}
       (layout/icon ["text-2xl"] icon-name)]
      [:div {:class ["flex" "flex-col" "gap-1" "min-w-0"]}
       [:div {:class ["flex" "flex-wrap" "items-center" "gap-2"]}
        [:h2 {:class ["font-headline" "text-headline-sm" "text-text-primary"]}
         title]
        [:span {:class (if linked? linked-badge-classes unlinked-badge-classes)}
         (if linked? (t :auth/linked) (t :auth/not-linked))]]
       (when linked?
         [:p {:class ["font-label" "text-label-sm" "text-on-surface-variant"
                      "tabular-nums"]}
          (t :auth/key-label) key-label])
       (when linked?
         [:p {:class ["font-body" "text-body-sm" "text-text-muted" "tabular-nums"]}
          (t :auth/last-used) last-used])]]
     [:div {:class ["flex" "items-center" "gap-3" "self-end" "sm:self-center" "shrink-0"]}
      (if linked?
        [:button {:type "button"
                  :data-on:click (str "document.getElementById('unlink-" method "-modal').showModal()")
                  :class unlink-button-classes}
         (t :auth/unlink)]
        [:a {:href link-url
             :class link-button-classes}
         description])]
     (when linked?
       (unlink-modal t {:method method :unlink-url unlink-url}))]))

(defn linked-identities
  [{:keys [error lightning nostr translator locale]}]
  (let [t (translation/translator-fn translator locale)]
    [:div {:class ["max-w-4xl" "mx-auto" "flex" "flex-col" "gap-8"]}
     [:div {:class ["flex" "flex-col" "gap-2"]}
      [:nav {:aria-label "Breadcrumb"
             :class ["flex" "items-center" "gap-2" "text-text-muted"]}
       [:span {:class ["font-label" "text-label-sm" "uppercase"]} (t :auth/settings)]
       (layout/icon ["text-sm"] "chevron_right")
       [:span {:class ["font-label" "text-label-sm" "uppercase" "text-primary-fixed"]
               :aria-current "page"}
        (t :auth/linked-identities)]]
      [:h1 {:class ["font-headline" "text-headline-lg" "text-text-primary" "text-balance"]}
       (t :auth/linked-identities)]
      [:p {:class ["font-body" "text-body-md" "text-on-surface-variant" "max-w-2xl" "text-pretty"]}
       (t :auth/linked-identities-desc)]]
     (when error
       [:div {:role "alert"
              :class ["p-4" "rounded-lg" "bg-surface-container" "border"
                      "border-status-error/40" "flex" "items-start" "gap-3"]}
        (layout/icon ["text-xl" "text-status-error" "mt-0.5"] "error")
        [:p {:class ["font-body" "text-body-sm" "text-status-error"]} error]])
     [:div {:class ["grid" "grid-cols-1" "gap-4"]}
      (identity-card t {:method "lightning"
                        :title (t :auth/lightning-title)
                        :icon-name "bolt"
                        :description (t :auth/link-lightning)
                        :identity lightning})
      (identity-card t {:method "nostr"
                        :title (t :auth/nostr-title)
                        :icon-name "key"
                        :description (t :auth/link-nostr)
                        :identity nostr})]
     [:div {:class ["p-5" "rounded-xl" "bg-surface-container" "border"
                    "border-border-subtle" "flex" "items-start" "gap-3"]}
      (layout/icon ["text-xl" "text-primary-fixed" "mt-0.5"] "shield")
      [:div {:class ["flex" "flex-col" "gap-1"]}
       [:span {:class ["font-label" "text-label-sm" "uppercase" "text-text-primary"]}
        (t :auth/unified-account)]
       [:p {:class ["font-body" "text-body-sm" "text-on-surface-variant" "text-pretty"]}
        (t :auth/unified-account-desc)]]]]))
