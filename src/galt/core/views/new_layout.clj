(ns galt.core.views.new-layout
  (:require [clojure.string :as str]
            [galt.core.adapters.presentation-helpers :as presentation-helpers]
            [galt.core.infrastructure.version :as version]
            [galt.core.views.assets :as assets]
            [hiccup.util :as hu]))

(def ^:private base-nav-items
  [{:title "Connect" :href "/connect" :icon "hub" :tab-icon "hub"}
   {:title "Learn" :href "/learn" :icon "school" :tab-icon "auto_stories"}
   {:title "Events" :href "/events" :icon "calendar_month" :tab-icon "calendar_month"}
   {:title "About" :href "/about" :icon "explore" :tab-icon "explore"}])

(defn- nav-items
  [model]
  (cond-> base-nav-items
    (:admin? model) (conj {:title "Admin" :href "/learn/admin" :icon "tune" :tab-icon "tune"})))

;; inactive and active anchors of the header nav, as in lesson.html
(def ^:private nav-link-classes
  ["relative" "flex" "items-center" "gap-2" "py-2" "font-body" "text-body-sm" "font-medium"
   "tracking-wide" "text-text-muted" "hover:text-text-primary" "transition-all" "duration-200"
   "group"])

(def ^:private nav-link-active-classes
  ["relative" "flex" "items-center" "gap-2" "py-2" "font-body" "text-body-sm" "font-semibold"
   "tracking-wide" "text-primary" "drop-shadow-[0_0_8px_rgba(245,194,66,0.35)]"
   "transition-all" "duration-200" "after:content-['']" "after:absolute" "after:bottom-0"
   "after:left-0" "after:right-0" "after:h-[2px]" "after:bg-primary" "after:rounded-full"
   "after:shadow-[0_0_10px_#f5c242]"])

(def ^:private tab-classes
  ["flex" "flex-col" "items-center" "justify-center" "min-w-[52px]" "min-h-[44px]" "gap-0.5"
   "text-text-muted" "hover:text-text-primary" "transition-colors"])

(def ^:private tab-active-classes
  ["relative" "flex" "flex-col" "items-center" "justify-center" "min-w-[52px]" "min-h-[44px]"
   "gap-0.5" "font-semibold" "text-primary" "transition-colors"])

(def ^:private tab-icon-classes
  ["text-[21px]"])

(def ^:private tab-icon-active-classes
  ["text-[21px]" "drop-shadow-[0_0_8px_rgba(245,194,66,0.6)]"])

(def ^:private tab-label-classes
  ["font-label" "text-[10px]" "tracking-wider" "uppercase"])

(def ^:private tab-label-active-classes
  ["font-label" "text-[10px]" "tracking-wider" "uppercase" "font-semibold"
   "drop-shadow-[0_0_6px_rgba(245,194,66,0.4)]"])

(def ^:private page-container-classes
  ["max-w-[1440px]" "mx-auto" "px-6" "lg:px-12"])

(def ^:private legacy-head-tags
  [[:link {:rel "stylesheet" :href "https://cdn.jsdelivr.net/npm/bulma@1.0.4/css/bulma.min.css"}]
   [:link {:rel "stylesheet" :href "/assets/css/style.css"}]
   [:script {:src "https://kit.fontawesome.com/cb70718952.js" :crossorigin "anonymous"}]
   [:script {:src "https://cdn.jsdelivr.net/npm/scittle@0.8.32/dist/scittle.js"}]
   [:script {:src "https://cdn.jsdelivr.net/npm/scittle@0.8.32/dist/scittle.nrepl.js"}]
   [:script (hu/raw-string "var SCITTLE_NREPL_WEBSOCKET_PORT = 1340;")]
   [:script {:src "/assets/galt_js_helpers.js"}]])

(defn icon
  [classes name]
  [:span {:class (conj classes "material-symbols-outlined")} name])

(def primary-button-classes
  ["inline-flex" "items-center" "justify-center" "gap-2" "px-5" "py-3" "rounded-lg"
   "font-label" "text-label-md" "uppercase" "tracking-wider" "text-on-primary" "bg-primary"
   "hover:text-on-primary-fixed" "hover:bg-primary-fixed" "transition-colors"])

(def secondary-button-classes
  ["inline-flex" "items-center" "justify-center" "gap-2" "px-5" "py-3" "rounded-lg"
   "font-label" "text-label-md" "uppercase" "tracking-wider" "border" "border-border"
   "text-text-primary" "bg-surface-container-high" "hover:bg-surface-container-highest"
   "transition-colors"])

(defn content
  [hiccup]
  [:main {:id "content"
          :class ["flex-1" "w-full" "pt-16" "md:pt-20" "pb-28" "md:pb-8" "bg-transparent"]}
   [:div {:class (into page-container-classes ["w-full"])}
    hiccup]])

(defn- matches?
  [path href]
  (or (= path href) (str/starts-with? path (str href "/"))))

(defn- current?
  [model item]
  (let [path (or (:path model) "")]
    (and (matches? path (:href item))
         (not-any? #(and (matches? path (:href %))
                         (> (count (:href %)) (count (:href item))))
                   (nav-items model)))))

(defn- brand
  []
  [:a {:class ["flex" "items-center" "gap-3" "group"] :href "/"}
   [:span {:class ["flex" "items-center" "justify-center" "w-8" "h-8" "rounded"
                   "bg-surface-container-high" "border" "border-border-gold" "text-primary-fixed"
                   "font-headline" "text-headline-sm" "transition-transform" "duration-300"
                   "group-hover:scale-105" "shadow-[0_0_8px_rgba(245,194,66,0.2)]"]}
    "G"]
   [:div {:class ["flex" "flex-col" "leading-none"]}
    [:span {:class ["font-headline" "text-headline-sm" "font-semibold" "tracking-tight" "text-primary-fixed"]}
     "GALT"]
    [:span {:class ["font-label" "text-[9px]" "tracking-widest" "uppercase" "text-secondary"
                    "font-medium" "-mt-0.5"]}
     "ACADEMY"]]])

(defn- nav-link
  [model {title :title href :href icon-name :icon :as item}]
  (let [active? (current? model item)]
    [:a (cond-> {:href href
                 :class (if active? nav-link-active-classes nav-link-classes)}
          active? (assoc :aria-current "page"))
     (icon ["text-[18px]" (if active? "text-primary" "text-text-muted group-hover:text-primary-fixed transition-colors")]
           icon-name)
     [:span title]]))

(defn- theme-toggle
  []
  [:button {:type "button"
            :data-theme-toggle true
            :aria-pressed "false"
            :aria-label "Switch to light theme"
            :title "Switch theme"
            :class ["flex" "items-center" "justify-center" "gap-1.5" "w-[88px]" "px-2.5" "py-1"
                    "shrink-0" "cursor-pointer" "select-none" "rounded-full"
                    "font-label" "text-[10px]" "uppercase" "tracking-wider" "font-semibold"
                    "bg-surface-container" "border" "border-border" "text-text-muted"
                    "hover:bg-surface-container-high" "hover:text-text-primary"
                    "transition-colors"]}
   (icon ["text-[16px]" "text-secondary"] "light_mode")
   [:span {:data-theme-label true} "Light"]])

(def ^:private account-menu-item-classes
  ["flex" "items-center" "gap-2" "px-4" "py-2.5" "text-body-sm" "text-text-primary"
   "hover:bg-surface-container-high" "hover:text-primary-fixed" "transition-colors"])

(def ^:private account-menu-panel-classes
  ["hidden" "absolute" "right-0" "top-full" "mt-2" "w-56" "z-50" "rounded-xl" "border"
   "border-border-subtle" "bg-surface-container-high" "py-2" "shadow-xl"])

(defn- avatar
  [user]
  [:span {:class ["w-9" "h-9" "rounded-full" "shrink-0" "overflow-hidden"
                  "bg-surface-container" "border" "border-border-gold/30"
                  "flex" "items-center" "justify-center"
                  "shadow-[0_0_10px_rgba(245,194,66,0.15)]"
                  "group-hover:border-primary/60" "group-hover:scale-105" "transition-all"]}
   (if (:placeholder? user)
     (icon ["text-[18px]" "text-primary-fixed"] "person")
     [:img {:class ["w-full" "h-full" "object-cover"]
            :src (or (not-empty (:avatar user))
                     presentation-helpers/default-user-avatar)
            :alt ""}])])

(defn- account-menu-entry
  [{:keys [title href icon-name]}]
  [:a {:href href :role "menuitem" :class account-menu-item-classes}
   (icon ["text-[18px]" "text-text-muted"] icon-name)
   [:span title]])

(defn- account-menu
  [user]
  [:div {:class ["relative" "shrink-0"]
         :data-signals "{accountMenuOpen: false}"
         :data-on:keydown__window "evt.key === 'Escape' && ($accountMenuOpen = false)"
         :data-on:click__outside "$accountMenuOpen = false"}
   [:button {:type "button"
             :aria-haspopup "menu"
             :data-attr:aria-expanded "$accountMenuOpen ? 'true' : 'false'"
             :aria-label "Account menu"
             :data-on:click "$accountMenuOpen = !$accountMenuOpen"
             :class ["group" "flex" "items-center" "gap-2" "shrink-0" "cursor-pointer" "p-0"]}
    (avatar user)
    [:span {:class ["hidden" "sm:inline" "font-label" "text-label-sm" "tracking-wide"
                    "text-text-primary"]}
     (:name user)]
    (icon ["text-[18px]" "text-text-muted"] "expand_more")]
   [:div {:role "menu"
          :data-class:hidden "!$accountMenuOpen"
          :class account-menu-panel-classes}
    (account-menu-entry {:title "Profile" :href "/users/me" :icon-name "person"})
    (account-menu-entry {:title "Linked identities" :href "/users/me/identities" :icon-name "link"})
    (account-menu-entry {:title "Invitations" :href "/invitations" :icon-name "mail"})
    [:form {:method "post" :action "/logout"}
     [:button {:type "submit" :role "menuitem" :class account-menu-item-classes}
      (icon ["text-[18px]" "text-text-muted"] "logout")
      [:span "Log out"]]]]])

(defn- anonymous-avatar
  [user]
  [:a {:class ["group" "flex" "items-center" "gap-2" "shrink-0"]
       :href "/login"
       :title (:name user)}
   (avatar user)
   [:span {:class ["hidden" "sm:inline" "font-label" "text-label-sm" "tracking-wide"
                   "text-text-primary"]}
    (:name user)]])

(defn- header-avatar
  [model]
  (if (:signed-in? model)
    (account-menu (:user model))
    (anonymous-avatar (:user model))))

;; the search field and rank pill of the reference are left out
(defn- header
  [model]
  [:header {:class ["fixed" "top-0" "left-0" "w-full" "z-50" "bg-canvas-base/80"
                    "backdrop-blur-xl" "border-b" "border-border"]}
   [:div {:class (into page-container-classes
                        ["h-16" "md:h-20" "flex" "items-center" "justify-between" "gap-4"])}
    [:div {:class ["flex" "items-center" "gap-6" "lg:gap-8"]}
     (brand)
     (when-not (:auth? model)
       (into [:nav {:class ["hidden" "md:flex" "items-center" "gap-6" "lg:gap-7"]}]
             (map (partial nav-link model) (nav-items model))))]
    [:div {:class ["flex" "items-center" "gap-3" "shrink-0"]}
     (theme-toggle)
     (when-not (:auth? model)
       (header-avatar model))]]])

(defn- tab
  [model {:keys [title href tab-icon] :as item}]
  (let [active? (current? model item)]
    [:a (cond-> {:href href
                 :class (if active? tab-active-classes tab-classes)}
          active? (assoc :aria-current "page"))
     (icon (if active? tab-icon-active-classes tab-icon-classes) tab-icon)
     [:span {:class (if active? tab-label-active-classes tab-label-classes)} title]]))

(defn- tab-bar
  [model]
  [:nav {:aria-label "Mobile Navigation"
         :class ["fixed" "bottom-0" "left-0" "w-full" "z-50" "md:hidden" "pb-safe"
                 "bg-surface-container-lowest/90" "backdrop-blur-xl" "border-t" "border-border"
                 "shadow-[0_-2px_16px_rgba(0,0,0,0.4)]"]}
   (into [:div {:class ["flex" "items-center" "justify-around" "h-16" "px-2"]}]
         (map (partial tab model) (nav-items model)))])

(defn- footer
  []
  [:div {:class ["hidden" "md:block" "w-full" "bg-surface-container-lowest" "border-t"
                 "border-border-subtle" "mt-12" "py-8"]}
   [:footer
    [:div {:class (into page-container-classes
                         ["flex" "flex-col" "sm:flex-row" "items-center" "justify-between"
                          "gap-4" "text-on-surface-variant" "font-label" "text-label-md"])}
     [:div (str "© " (java.time.Year/now) " Global Alliance for Libertarian Transformation. All Sovereignty Preserved.")]
     [:div {:class ["flex" "items-center" "gap-6" "font-label" "text-label-sm"]}
      [:a {:href "https://github.com/galt-network/galt" :target "_blank"
           :class ["hover:text-text-primary"]}
       "Source code"]
      [:a {:href (str "https://github.com/galt-network/galt/tree/" (version/commit-hash))
           :target "_blank" :class ["hover:text-text-primary"]}
       "Version: " (version/commit-hash) " " (System/getenv "GALT_ENV")]]]]])

;; `hidden` keeps the toast out of sight until Datastar runs; data-class toggles it
(defn- toast
  []
  [:div {:id "notification-container"
         :class ["hidden" "fixed" "top-4" "left-1/2" "z-[60]" "-translate-x-1/2" "max-w-sm"
                 "rounded-xl" "border" "border-border-subtle" "bg-surface-container-high"
                 "px-4" "py-3" "shadow-lg"]
         :data-class:hidden "!$notification-visible"
         :data-class:border-status-error "$notification-is-danger"}
   [:button {:type "button" :aria-label "Dismiss"
             :class ["absolute" "top-1" "right-2" "text-text-muted"]
             :data-on:click "$notification-visible = false"}
    (icon ["text-[18px]"] "close")]
   [:p {:class ["pr-6" "text-body-sm" "text-on-surface"] :data-text "$notification-text"}]])

(defn main-layout
  [model]
  [:html {:class "dark" :lang "en"}
   [:head
    [:meta {:charset "utf-8"}]
    [:meta {:name "viewport" :content "width=device-width, initial-scale=1"}]
    ;; apply the saved theme before first paint so a light reload never flashes dark
    [:script (hu/raw-string "(function(){try{if(localStorage.getItem('galt-theme')==='light'){var r=document.documentElement;r.classList.remove('dark');r.classList.add('light')}}catch(e){}})()")]
    [:title (or (:document-title model) (str (:page-title model) " | Galt"))]
    [:link {:rel "stylesheet"
            :href "https://fonts.googleapis.com/css2?family=JetBrains+Mono:wght@400;500;600&family=Playfair+Display:ital,wght@0,500;0,600;0,700;1,500&family=Plus+Jakarta+Sans:wght@400;500;600;700&display=swap"}]
    [:link {:rel "stylesheet"
            :href "https://fonts.googleapis.com/css2?family=Material+Symbols+Outlined:opsz,wght,FILL,GRAD@20..48,100..700,0..1,-50..200"}]
    [:link {:rel "stylesheet" :href "/assets/css/tailwind.css"}]
    (when (:legacy-assets? model) (seq legacy-head-tags))
    (seq (:head-tags model))
    [:script {:type "module"
              :src assets/datastar-bundle-url}]]
   [:body {:class ["text-on-surface" "font-body" "text-body-md" "min-h-screen" "flex" "flex-col"
                   "selection:bg-primary" "selection:text-on-primary"]
           :data-init "@get('/live-sse')"}
    (header model)
    (content (:content model))
    (toast)
    (when-not (:auth? model) (tab-bar model))
    (when-not (:auth? model) (footer))
    [:script (hu/raw-string "(function(){var b=document.querySelector('[data-theme-toggle]');if(!b)return;function s(){var l=document.documentElement.classList.contains('light');b.setAttribute('aria-pressed',String(l));b.setAttribute('aria-label',l?'Switch to dark theme':'Switch to light theme');b.querySelector('.material-symbols-outlined').textContent=l?'dark_mode':'light_mode';b.querySelector('.material-symbols-outlined').classList.toggle('text-primary-fixed',l);b.querySelector('.material-symbols-outlined').classList.toggle('text-secondary',!l);b.querySelector('[data-theme-label]').textContent=l?'Dark':'Light'}s();b.addEventListener('click',function(){var r=document.documentElement,l=r.classList.contains('light');r.classList.toggle('light',!l);r.classList.toggle('dark',l);try{localStorage.setItem('galt-theme',l?'dark':'light')}catch(e){}s()})})()")]]])
