(ns galt.auth.adapters.presentation.nostr-login
  (:require [galt.core.views.new-layout :as layout]))

(def ^:private page-classes
  ["flex" "flex-col" "items-center" "justify-center" "gap-6"
   "min-h-[calc(100vh-16rem)]" "py-10" "sm:py-12"])

(def ^:private card-classes
  ["w-full" "max-w-xl" "bg-surface-container-low" "border" "border-border-gold/30"
   "rounded-xl" "p-6" "sm:p-8" "shadow-xl" "flex" "flex-col" "gap-6"])

(def ^:private primary-button-classes
  ["w-full" "inline-flex" "items-center" "justify-center" "gap-2" "px-4" "py-3"
   "rounded-lg" "bg-primary" "hover:bg-primary-fixed" "text-on-primary"
   "font-label-sm" "text-label-sm" "uppercase" "transition-colors" "duration-150"
   "cursor-pointer" "disabled:opacity-50" "disabled:cursor-not-allowed"
   "focus-visible:outline-none" "focus-visible:ring-2" "focus-visible:ring-primary"])

(def ^:private secondary-button-classes
  ["inline-flex" "items-center" "justify-center" "gap-2" "px-4" "py-2.5" "rounded-lg"
   "bg-surface-container-high" "hover:bg-surface-container-highest"
   "border" "border-border-gold/30" "text-text-primary" "font-label-md" "text-label-md"
   "uppercase" "transition-colors" "duration-150" "cursor-pointer"
   "disabled:opacity-50" "disabled:cursor-not-allowed"
   "focus-visible:outline-none" "focus-visible:ring-2" "focus-visible:ring-primary"])

(def ^:private tab-button-classes
  ["px-3" "py-1" "rounded" "font-label-sm" "text-label-sm" "uppercase"
   "cursor-pointer" "whitespace-nowrap"])

(def ^:private modal-classes
  ["m-auto" "w-full" "max-w-md" "rounded-xl" "border" "border-border-gold/40"
   "bg-surface-container-low" "p-6" "text-text-primary" "shadow-2xl"
   "backdrop:bg-canvas-base/80"])

(defn- title-block
  [{:keys [link-mode?]}]
  [:div {:class ["flex" "flex-col" "gap-2"]}
   [:div {:class ["inline-flex" "self-start" "items-center" "gap-2" "px-3" "py-1"
                  "rounded-full" "bg-primary-container" "border" "border-border-gold/50"
                  "text-primary-fixed"]}
    (layout/icon ["text-base"] "key")
    [:span {:class ["font-label-sm" "text-label-sm" "uppercase"]} "NIP-07 · NIP-46"]]
   [:h1 {:class ["font-headline-lg" "text-headline-lg" "text-text-primary" "text-balance"]}
    (if link-mode? "Link Nostr" "Login with Nostr")]
   [:p {:class ["font-body-md" "text-body-md" "text-on-surface-variant" "text-pretty"]}
    (if link-mode?
      "Link the Nostr key you want to use for this account."
      "Sign in using a browser extension or connect a remote bunker signer.")]])

(defn- extension-card
  []
  [:div {:id "extension-card"
         :class ["p-5" "rounded-xl" "bg-surface-container" "border" "border-border-gold/40"
                 "flex" "flex-col" "gap-4"]}
   [:div {:class ["flex" "items-center" "justify-between" "gap-3"]}
    [:div {:class ["flex" "items-center" "gap-3" "min-w-0" "flex-1"]}
     (layout/icon ["text-2xl" "text-primary-fixed" "shrink-0"] "extension")
     [:div {:class ["flex" "flex-col" "min-w-0"]}
      [:span {:class ["font-headline-sm" "text-headline-sm" "text-text-primary"]}
       "Browser Extension"]
      [:span {:id "ext-status-text"
              :data-text "$state === 'no-ext' ? 'No extension detected' : 'window.nostr detected · Ready to sign'"
              :class ["font-body-sm" "text-body-sm" "text-on-surface-variant"]}
       "window.nostr detected · Ready to sign"]]]
    [:span {:id "ext-badge"
            :data-text "$state === 'no-ext' ? 'Not detected' : 'Detected'"
            :data-class "$state === 'no-ext' ? 'bg-surface-container-highest border-status-error/40 text-status-error' : 'bg-primary-container border-border-gold/40 text-primary-fixed'"
            :class ["shrink-0" "px-2.5" "py-0.5" "rounded-full" "border"
                    "font-label-sm" "text-label-sm" "uppercase"]}
     "Detected"]]
   [:button {:id "ext-login-btn"
             :type "button"
             :data-attr:disabled "$state !== 'ready'"
             :data-on:click "window.galtNostr.extensionLogin()"
             :data-text "$state === 'signing' ? 'Waiting for signature…' : 'Continue with browser extension'"
             :class primary-button-classes}
    (layout/icon ["text-lg" "shrink-0"] "verified_user")]])

(defn- remote-signer-card
  [{:keys [connect-qr-url]}]
  [:div {:class ["p-5" "rounded-xl" "bg-surface-container-lowest" "border"
                 "border-border-subtle" "flex" "flex-col" "gap-4"]}
   [:div {:class ["flex" "flex-col" "sm:flex-row" "sm:items-center"
                  "justify-between" "gap-3"]}
    [:div {:class ["min-w-0"]}
     [:h2 {:class ["font-headline-sm" "text-headline-sm" "text-text-primary"]}
      "Remote signer (bunker)"]
     [:p {:class ["font-body-sm" "text-body-sm" "text-text-muted"]}
      "Works with Amber, nsec.app, or Nostr Connect"]]
    [:div {:class ["inline-flex" "shrink-0" "self-start" "p-1" "rounded-lg"
                   "bg-surface-container" "border" "border-border-subtle"]}
     [:button {:id "tab-uri-btn"
               :type "button"
               :data-on:click "$tab = 'paste'"
               :data-attr:aria-pressed "$tab === 'paste'"
               :aria-pressed "true"
               :data-class "$tab === 'paste' ? 'bg-primary text-on-primary' : 'text-text-muted hover:text-text-primary'"
               :class tab-button-classes}
      "Paste URI"]
     [:button {:id "tab-qr-btn"
               :type "button"
               :data-on:click "$tab = 'qr'; window.galtNostr.startQr()"
               :data-attr:aria-pressed "$tab === 'qr'"
               :aria-pressed "false"
               :data-class "$tab === 'qr' ? 'bg-primary text-on-primary' : 'text-text-muted hover:text-text-primary'"
               :class tab-button-classes}
      "Scan QR"]]]
   [:div {:id "bunker-uri-panel"
          :data-show "$tab === 'paste'"
          :class ["flex" "flex-col" "gap-3"]}
    [:label {:for "bunker-uri"
             :class ["font-label-sm" "text-label-sm" "uppercase" "text-on-surface-variant"]}
     "Bunker or NostrConnect URI"]
    [:div {:class ["flex" "flex-col" "sm:flex-row" "gap-2.5"]}
     [:input {:id "bunker-uri"
              :type "text"
              :data-bind:uri ""
              :placeholder "bunker://npub1... or nostrconnect://..."
              :autocomplete "off"
              :class ["flex-1" "px-3.5" "py-2.5" "rounded" "bg-surface-container"
                      "border" "border-border-subtle" "focus:border-border-gold"
                      "text-on-surface" "font-label-sm" "text-label-sm"
                      "placeholder:text-text-muted"
                      "focus-visible:outline-none" "focus-visible:ring-2"
                      "focus-visible:ring-primary"]}]
     [:button {:type "button"
               :data-on:click "window.galtNostr.connect($uri)"
               :data-attr:disabled "$state === 'signing' || $state === 'connecting'"
               :class (into ["shrink-0"] secondary-button-classes)}
      [:span "Connect Signer"]]]
    [:p {:class ["font-body-sm" "text-body-sm" "text-text-muted" "text-pretty"]}
     "In Amber or nsec.app, create a new connection and copy the bunker URI here."]]
   [:div {:id "bunker-qr-panel"
          :data-show "$tab === 'qr'"
          :class ["flex" "flex-col" "items-center" "text-center" "gap-3" "py-2"]}
    [:div {:class ["p-3" "bg-white" "rounded-lg" "border" "border-border-gold/40"]}
     [:img {:alt "Pairing QR code"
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
     [:span {:class ["font-body-sm" "text-body-sm" "text-text-muted"]}
      "Preparing QR code…"]]
    [:p {:class ["font-body-sm" "text-body-sm" "text-text-muted" "max-w-xs"]}
     "Scan with Amber or any NIP-46 mobile signer to pair."]]])

(defn- feedback-block
  []
  [:div {:id "nostr-feedback"
         :data-show "$state === 'signing' || $state === 'connecting' || $state === 'rejected'"
         :class ["p-4" "rounded-lg" "border" "border-border-subtle"
                 "bg-surface-container" "flex" "items-center"
                 "justify-between" "gap-3"]}
   [:div {:class ["flex" "items-center" "gap-3"]}
    (layout/icon ["text-xl" "text-primary-fixed" "animate-spin"] "sync")
    [:p {:data-text "$feedback"
         :class ["font-body-sm" "text-body-sm" "text-text-muted"]}]]
   [:button {:type "button"
             :data-show "$state === 'rejected'"
             :data-on:click "$state = 'ready'; $feedback = ''"
             :class (into ["px-3" "py-1.5"] secondary-button-classes)}
    "Retry"]])

(defn- help-modal
  []
  [:dialog {:id "nostr-help-modal"
            :aria-labelledby "nostr-help-title"
            :class modal-classes}
   [:form {:method "dialog"
           :class ["flex" "flex-col" "gap-4"]}
    [:div {:class ["flex" "items-start" "justify-between" "gap-4"]}
     [:h2 {:id "nostr-help-title"
           :class ["font-headline-md" "text-headline-md" "text-text-primary"]}
      "Getting started with Nostr"]
     [:button {:type "submit"
               :aria-label "Close modal"
               :class ["p-1" "rounded" "text-text-muted" "hover:text-text-primary"
                       "cursor-pointer"]}
      (layout/icon ["text-xl"] "close")]]
    [:p {:class ["font-body-sm" "text-body-sm" "text-on-surface-variant" "text-pretty"]}
     "Nostr uses cryptographic keys instead of usernames and passwords. Your public key is your identity, and your signer approves logins without exposing your private key."]
    [:div {:class ["flex" "flex-col" "gap-2.5" "p-3.5" "rounded-lg"
                   "bg-surface-container" "border" "border-border-subtle"]}
     [:span {:class ["font-label-sm" "text-label-sm" "uppercase" "text-primary-fixed"]}
      "Recommended Signers"]
     [:ul {:class ["flex" "flex-col" "gap-1.5" "font-body-sm" "text-body-sm"
                   "text-text-primary"]}
      [:li "Alby or nos2x — browser extensions"]
      [:li "Amber — Android NIP-46 signer"]
      [:li "nsec.app — web remote signer"]]]
    [:div {:class ["flex" "justify-end" "pt-2"]}
     [:button {:type "submit"
               :class ["px-4" "py-2" "rounded-lg" "bg-primary" "hover:bg-primary-fixed"
                       "text-on-primary" "font-label-md" "text-label-md" "uppercase"
                       "cursor-pointer"]}
      "Got it"]]]])

(defn nostr-login
  [{:keys [link-mode? cancel-url relays origin challenge-url verify-url connect-qr-url]}]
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
    (title-block {:link-mode? link-mode?})
    (extension-card)
    (remote-signer-card {:connect-qr-url connect-qr-url})
    (feedback-block)
    [:div {:class ["pt-2" "border-t" "border-border-subtle" "flex" "flex-wrap"
                   "items-center" "justify-between" "gap-3"]}
     [:a {:href cancel-url
          :class ["font-label-sm" "text-label-sm" "uppercase" "text-text-muted"
                  "hover:text-text-primary" "transition-colors" "duration-150"
                  "rounded" "px-2" "py-1"
                  "focus-visible:outline-none" "focus-visible:ring-2"
                  "focus-visible:ring-primary"]}
      "Cancel"]
     [:button {:type "button"
               :data-on:click "document.getElementById('nostr-help-modal').showModal()"
               :class ["inline-flex" "items-center" "gap-1.5" "font-body-sm" "text-body-sm"
                       "text-primary-fixed" "hover:underline" "cursor-pointer"
                       "rounded" "px-2" "py-1"
                       "focus-visible:outline-none" "focus-visible:ring-2"
                       "focus-visible:ring-primary"]}
      (layout/icon ["text-base"] "help")
      [:span "I don't have Nostr yet"]]]]
   (help-modal)
   [:script {:type "module" :src "/assets/js/nostr_login.js"}]])
