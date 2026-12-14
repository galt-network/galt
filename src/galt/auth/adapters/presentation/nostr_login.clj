(ns galt.auth.adapters.presentation.nostr-login
  (:require [galt.core.views.new-layout :as layout]
            [galt.shared.translation :as translation]))

(def ^:private page-classes
  ["flex" "flex-col" "items-center" "justify-center" "gap-6"
   "min-h-[calc(100vh-16rem)]" "py-10" "sm:py-12"])

(def ^:private card-classes
  ["w-full" "max-w-xl" "bg-surface-container-low" "border" "border-border-gold/30"
   "rounded-xl" "p-6" "sm:p-8" "shadow-xl" "flex" "flex-col" "gap-6"])

(def ^:private primary-button-classes
  ["w-full" "inline-flex" "items-center" "justify-center" "gap-2" "px-4" "py-3"
   "rounded-lg" "bg-primary" "hover:text-on-primary-fixed" "hover:bg-primary-fixed" "text-on-primary"
   "font-label" "text-label-sm" "uppercase" "transition-colors" "duration-150"
   "cursor-pointer" "disabled:opacity-50" "disabled:cursor-not-allowed"
   "focus-visible:outline-none" "focus-visible:ring-2" "focus-visible:ring-primary"])

(def ^:private secondary-button-classes
  ["inline-flex" "items-center" "justify-center" "gap-2" "px-4" "py-2.5" "rounded-lg"
   "bg-surface-container-high" "hover:bg-surface-container-highest"
   "border" "border-border-gold/30" "text-text-primary" "font-label" "text-label-md"
   "uppercase" "transition-colors" "duration-150" "cursor-pointer"
   "disabled:opacity-50" "disabled:cursor-not-allowed"
   "focus-visible:outline-none" "focus-visible:ring-2" "focus-visible:ring-primary"])

(def ^:private tab-button-classes
  ["px-3" "py-1" "rounded" "font-label" "text-label-sm" "uppercase"
   "cursor-pointer" "whitespace-nowrap"])

(def ^:private modal-classes
  ["m-auto" "w-full" "max-w-md" "rounded-xl" "border" "border-border-gold/40"
   "bg-surface-container-low" "p-6" "text-text-primary" "shadow-2xl"
   "backdrop:bg-canvas-base/80"])

(defn- title-block
  [t {:keys [link-mode?]}]
  [:div {:class ["flex" "flex-col" "gap-2"]}
   [:div {:class ["inline-flex" "self-start" "items-center" "gap-2" "px-3" "py-1"
                  "rounded-full" "bg-primary-container" "border" "border-border-gold/50"
                  "text-primary-fixed"]}
    (layout/icon ["text-base"] "key")
    [:span {:class ["font-label" "text-label-sm" "uppercase"]} "NIP-07 · NIP-46"]]
   [:h1 {:class ["font-headline" "text-headline-lg" "text-text-primary" "text-balance"]}
    (if link-mode? (t :auth/link-nostr) (t :auth/login-nostr))]
   [:p {:class ["font-body" "text-body-md" "text-on-surface-variant" "text-pretty"]}
    (if link-mode?
      (t :auth/link-nostr-desc)
      (t :auth/nostr-login-desc))]])

(defn- extension-card
  [t]
  (let [no-ext (pr-str (t :auth/no-ext-detected))
        ext-ready (pr-str (t :auth/ext-ready))
        not-detected (pr-str (t :auth/not-detected))
        detected (pr-str (t :auth/detected))
        waiting (pr-str (t :auth/waiting-signature))
        cont (pr-str (t :auth/continue-extension))]
    [:div {:id "extension-card"
           :class ["p-5" "rounded-xl" "bg-surface-container" "border" "border-border-gold/40"
                   "flex" "flex-col" "gap-4"]}
     [:div {:class ["flex" "items-center" "justify-between" "gap-3"]}
      [:div {:class ["flex" "items-center" "gap-3" "min-w-0" "flex-1"]}
       (layout/icon ["text-2xl" "text-primary-fixed" "shrink-0"] "extension")
       [:div {:class ["flex" "flex-col" "min-w-0"]}
        [:span {:class ["font-headline" "text-headline-sm" "text-text-primary"]}
         (t :auth/browser-extension)]
        [:span {:id "ext-status-text"
                :data-text (str "$state === 'no-ext' ? " no-ext " : " ext-ready)
                :class ["font-body" "text-body-sm" "text-on-surface-variant"]}
         (t :auth/ext-ready)]]]
      [:span {:id "ext-badge"
              :data-text (str "$state === 'no-ext' ? " not-detected " : " detected)
              :data-class "$state === 'no-ext' ? 'bg-surface-container-highest border-status-error/40 text-status-error' : 'bg-primary-container border-border-gold/40 text-primary-fixed'"
              :class ["shrink-0" "px-2.5" "py-0.5" "rounded-full" "border"
                      "font-label" "text-label-sm" "uppercase"]}
       (t :auth/detected)]]
     [:button {:id "ext-login-btn"
               :type "button"
               :data-attr:disabled "$state !== 'ready'"
               :data-on:click "window.galtNostr.extensionLogin()"
               :data-text (str "$state === 'signing' ? " waiting " : " cont)
               :class primary-button-classes}
      (layout/icon ["text-lg" "shrink-0"] "verified_user")]]))

(defn- remote-signer-card
  [t {:keys [connect-qr-url]}]
  [:div {:class ["p-5" "rounded-xl" "bg-surface-container-lowest" "border"
                 "border-border-subtle" "flex" "flex-col" "gap-4"]}
   [:div {:class ["flex" "flex-col" "sm:flex-row" "sm:items-center"
                  "justify-between" "gap-3"]}
    [:div {:class ["min-w-0"]}
     [:h2 {:class ["font-headline" "text-headline-sm" "text-text-primary"]}
      (t :auth/remote-signer)]
     [:p {:class ["font-body" "text-body-sm" "text-text-muted"]}
      (t :auth/remote-signer-desc)]]
    [:div {:class ["inline-flex" "shrink-0" "self-start" "p-1" "rounded-lg"
                   "bg-surface-container" "border" "border-border-subtle"]}
     [:button {:id "tab-uri-btn"
               :type "button"
               :data-on:click "$tab = 'paste'"
               :data-attr:aria-pressed "$tab === 'paste'"
               :aria-pressed "true"
               :data-class "$tab === 'paste' ? 'bg-primary text-on-primary' : 'text-text-muted hover:text-text-primary'"
               :class tab-button-classes}
      (t :auth/paste-uri)]
     [:button {:id "tab-qr-btn"
               :type "button"
               :data-on:click "$tab = 'qr'; window.galtNostr.startQr()"
               :data-attr:aria-pressed "$tab === 'qr'"
               :aria-pressed "false"
               :data-class "$tab === 'qr' ? 'bg-primary text-on-primary' : 'text-text-muted hover:text-text-primary'"
               :class tab-button-classes}
      (t :auth/scan-qr)]]]
   [:div {:id "bunker-uri-panel"
          :data-show "$tab === 'paste'"
          :class ["flex" "flex-col" "gap-3"]}
    [:label {:for "bunker-uri"
             :class ["font-label" "text-label-sm" "uppercase" "text-on-surface-variant"]}
     (t :auth/bunker-uri-label)]
    [:div {:class ["flex" "flex-col" "sm:flex-row" "gap-2.5"]}
     [:input {:id "bunker-uri"
              :type "text"
              :data-bind:uri ""
              :placeholder "bunker://npub1... or nostrconnect://..."
              :autocomplete "off"
              :class ["flex-1" "px-3.5" "py-2.5" "rounded" "bg-surface-container"
                      "border" "border-border-subtle" "focus:border-border-gold"
                      "text-on-surface" "font-label" "text-label-sm"
                      "placeholder:text-text-muted"
                      "focus-visible:outline-none" "focus-visible:ring-2"
                      "focus-visible:ring-primary"]}]
     [:button {:type "button"
               :data-on:click "window.galtNostr.connect($uri)"
               :data-attr:disabled "$state === 'signing' || $state === 'connecting'"
               :class (into ["shrink-0"] secondary-button-classes)}
      [:span (t :auth/connect-signer)]]]
    [:p {:class ["font-body" "text-body-sm" "text-text-muted" "text-pretty"]}
     (t :auth/bunker-help)]]
   [:div {:id "bunker-qr-panel"
          :data-show "$tab === 'qr'"
          :class ["flex" "flex-col" "items-center" "text-center" "gap-3" "py-2"]}
    [:div {:class ["p-3" "bg-white" "rounded-lg" "border" "border-border-gold/40"]}
     [:img {:alt (t :auth/pairing-qr-alt)
            :data-attr:src (str "$connectUri === '' ? '' : '"
                                connect-qr-url
                                "?uri=' + encodeURIComponent($connectUri)")
            :data-show "$connectUri !== ''"
            :class ["w-40" "h-40"]}]]
    [:div {:data-show "$connectUri === ''"
           :class ["w-40" "h-40" "flex" "flex-col" "items-center" "justify-center"
                   "gap-2" "rounded-lg" "border" "border-dashed" "border-border-gold/40"
                   "bg-surface-container"]}
     (layout/icon ["text-3xl" "text-text-muted"] "qr_code_2")
     [:span {:class ["font-body" "text-body-sm" "text-text-muted"]}
      (t :auth/preparing-qr)]]
    [:p {:class ["font-body" "text-body-sm" "text-text-muted" "max-w-xs"]}
     (t :auth/scan-amber-help)]]])

(defn- feedback-block
  [t]
  [:div {:id "nostr-feedback"
         :data-show "$state === 'signing' || $state === 'connecting' || $state === 'rejected'"
         :class ["p-4" "rounded-lg" "border" "border-border-subtle"
                 "bg-surface-container" "flex" "items-center"
                 "justify-between" "gap-3"]}
   [:div {:class ["flex" "items-center" "gap-3"]}
    (layout/icon ["text-xl" "text-primary-fixed" "animate-spin"] "sync")
    [:p {:data-text "$feedback"
         :class ["font-body" "text-body-sm" "text-text-muted"]}]]
   [:button {:type "button"
             :data-show "$state === 'rejected'"
             :data-on:click "$state = 'ready'; $feedback = ''"
             :class (into ["px-3" "py-1.5"] secondary-button-classes)}
    (t :auth/retry)]])

(defn- help-modal
  [t]
  [:dialog {:id "nostr-help-modal"
            :aria-labelledby "nostr-help-title"
            :class modal-classes}
   [:form {:method "dialog"
           :class ["flex" "flex-col" "gap-4"]}
    [:div {:class ["flex" "items-start" "justify-between" "gap-4"]}
     [:h2 {:id "nostr-help-title"
           :class ["font-headline" "text-headline-md" "text-text-primary"]}
      (t :auth/getting-started-nostr)]
     [:button {:type "submit"
               :aria-label (t :auth/close-modal)
               :class ["p-1" "rounded" "text-text-muted" "hover:text-text-primary"
                       "cursor-pointer"]}
      (layout/icon ["text-xl"] "close")]]
    [:p {:class ["font-body" "text-body-sm" "text-on-surface-variant" "text-pretty"]}
     (t :auth/nostr-help-body)]
    [:div {:class ["flex" "flex-col" "gap-2.5" "p-3.5" "rounded-lg"
                   "bg-surface-container" "border" "border-border-subtle"]}
     [:span {:class ["font-label" "text-label-sm" "uppercase" "text-primary-fixed"]}
      (t :auth/recommended-signers)]
     [:ul {:class ["flex" "flex-col" "gap-1.5" "font-body" "text-body-sm"
                   "text-text-primary"]}
      [:li (t :auth/signer-extensions)]
      [:li (t :auth/signer-amber)]
      [:li (t :auth/signer-nsec)]]]
    [:div {:class ["flex" "justify-end" "pt-2"]}
     [:button {:type "submit"
               :class ["px-4" "py-2" "rounded-lg" "bg-primary" "hover:text-on-primary-fixed" "hover:bg-primary-fixed"
                       "text-on-primary" "font-label" "text-label-md" "uppercase"
                       "cursor-pointer"]}
      (t :auth/got-it)]]]])

(defn nostr-login
  [{:keys [link-mode? cancel-url relays origin challenge-url verify-url connect-qr-url translator locale]}]
  (let [t (translation/translator-fn translator locale)]
    [:div {:class page-classes}
     [:div {:id "nostr-login"
            :data-relays relays
            :data-origin origin
            :data-challenge-url challenge-url
            :data-verify-url verify-url
            :data-signals:state "'ready'"
            :data-signals:feedback "''"
            :data-signals:tab "'paste'"
            :data-signals:connect-uri "''"
            :data-on:galt-nostr-state "$state = evt.detail.state; $feedback = evt.detail.message || ''"
            :data-on:galt-nostr-connect-uri "$connectUri = evt.detail.uri"
            :class card-classes}
      (title-block t {:link-mode? link-mode?})
      (extension-card t)
      (remote-signer-card t {:connect-qr-url connect-qr-url})
      (feedback-block t)
      [:div {:class ["pt-2" "border-t" "border-border-subtle" "flex" "flex-wrap"
                     "items-center" "justify-between" "gap-3"]}
       [:a {:href cancel-url
            :class ["font-label" "text-label-sm" "uppercase" "text-text-muted"
                    "hover:text-text-primary" "transition-colors" "duration-150"
                    "rounded" "px-2" "py-1"
                    "focus-visible:outline-none" "focus-visible:ring-2"
                    "focus-visible:ring-primary"]}
        (t :auth/cancel)]
       [:button {:type "button"
                 :data-on:click "document.getElementById('nostr-help-modal').showModal()"
                 :class ["inline-flex" "items-center" "gap-1.5" "font-body" "text-body-sm"
                         "text-primary-fixed" "hover:underline" "cursor-pointer"
                         "rounded" "px-2" "py-1"
                         "focus-visible:outline-none" "focus-visible:ring-2"
                         "focus-visible:ring-primary"]}
        (layout/icon ["text-base"] "help")
        [:span (t :auth/how-nostr-works)]]]]
     (help-modal t)
     [:script {:type "module" :src "/assets/js/nostr-login.js"}]]))
