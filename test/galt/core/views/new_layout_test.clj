(ns galt.core.views.new-layout-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [galt.core.infrastructure.web.helpers :as web-helpers]
            [galt.core.views.layout]
            [galt.core.views.new-layout :as new-layout]))

(def ^:private anonymous-user
  {:name "Login" :avatar "/assets/images/profile-user-account.svg" :href "/login"})

(defn- render
  ([user] (render user {}))
  ([user model]
   (web-helpers/render-html
     (new-layout/main-layout
       (merge {:page-title "Learn" :path "/learn" :user user :content [:p "Hello"]} model)))))

(defn- tab-bar-html
  [html]
  (re-find #"(?s)<nav aria-label=\"Mobile Navigation\".*?</nav>" html))

(defn- active-hrefs
  [html]
  (keep #(second (re-find #"href=\"([^\"]+)\"" %))
        (re-seq #"(?s)<a [^>]*aria-current=\"page\"[^>]*>" html)))

(deftest shell-is-the-dark-tailwind-page
  (let [html (render anonymous-user)]
    (is (str/starts-with? html "<html class=\"dark\" lang=\"en\">"))
    (is (str/includes? html "<title>Learn | Galt</title>"))
    (is (str/includes? html "href=\"/assets/css/tailwind.css\""))
    (is (str/includes? html "datastar"))
    (is (str/includes? html "<main"))
    (is (not (str/includes? html "bulma")))
    (is (not (str/includes? html "href=\"#\"")))))

(deftest legacy-pages-keep-their-assets-after-tailwind
  (let [html (render anonymous-user {:legacy-assets? true
                                     :head-tags [[:meta {:name "leaflet-css"}]]})
        tailwind-at (str/index-of html "/assets/css/tailwind.css")
        bulma-at (str/index-of html "bulma.min.css")
        fontawesome-at (str/index-of html "kit.fontawesome.com")]
    (is (str/includes? html "/assets/css/style.css"))
    (is (str/includes? html "/assets/galt_js_helpers.js"))
    (is (str/includes? html "name=\"leaflet-css\""))
    (is (and tailwind-at bulma-at fontawesome-at))
    (is (< tailwind-at bulma-at))
    (is (< bulma-at fontawesome-at))
    (is (str/includes? html "<main"))))

(deftest clean-pages-do-not-load-legacy-assets
  (let [html (render anonymous-user)]
    (is (not (str/includes? html "bulma.min.css")))
    (is (not (str/includes? html "kit.fontawesome.com")))
    (is (not (str/includes? html "/assets/galt_js_helpers.js")))))

(deftest navigation-links-only-to-existing-pages
  (let [html (render anonymous-user)
        tags (re-seq #"<a [^>]*>" html)
        tag-for (fn [href]
                  (some #(when (str/includes? % (str "href=\"" href "\"")) %) tags))]
    (doseq [href ["/" "/connect" "/learn" "/about" "/login"]]
      (is (string? (tag-for href))))
    (is (nil? (tag-for "/events")))
    (is (str/includes? (tag-for "/learn") "aria-current=\"page\""))
    (is (not (str/includes? (tag-for "/connect") "aria-current")))))

(deftest chrome-uses-the-widescreen-container
  (let [html (render anonymous-user)]
    (is (= 3 (count (re-seq #"max-w-\[1440px\]" html))))
    (is (not (str/includes? html "max-w-7xl")))
    (is (= 3 (count (re-seq #"px-6 lg:px-12" html))))))

(deftest anonymous-avatar-links-to-login
  (let [html (render anonymous-user)]
    (is (str/includes? html "href=\"/login\""))
    (is (not (str/includes? html "accountMenuOpen")))
    (is (not (str/includes? html "Log out")))))

(deftest signed-in-user-sees-name-and-account-menu
  (let [html (render {:name "Alice" :avatar "/a.png" :href "/users/me"}
                     {:signed-in? true})]
    (is (str/includes? html "Alice"))
    (is (str/includes? html "href=\"/users/me\""))
    (is (str/includes? html "Linked identities"))
    (is (str/includes? html "href=\"/users/me/identities\""))
    (is (str/includes? html "href=\"/invitations\""))
    (is (re-find #"<form[^>]*action=\"/logout\"[^>]*>" html))
    (is (re-find #"(?s)<form[^>]*action=\"/logout\"[^>]*>.*?Log out.*?</form>" html))))

(deftest signed-in-user-without-an-avatar-shows-the-default-user-avatar
  (let [html (render {:name "Alice" :avatar nil :href "/users/me"}
                     {:signed-in? true})]
    (is (str/includes? html "src=\"/assets/images/default-user-avatar.png\""))
    (is (not (str/includes? html "profile-user-account.svg")))))

(deftest account-menu-is-driven-by-a-signal-and-closes
  (let [html (render {:name "Alice" :avatar "/a.png" :href "/users/me"}
                     {:signed-in? true})]
    (is (str/includes? html "accountMenuOpen"))
    (is (str/includes? html "data-on:keydown__window"))
    (is (str/includes? html "Escape"))
    (is (str/includes? html "data-on:click__outside"))))

(deftest bottom-tab-bar-lists-main-navigation
  (let [bar (tab-bar-html (render anonymous-user))]
    (doseq [href ["/connect" "/learn" "/about"]]
      (is (str/includes? bar (str "href=\"" href "\""))))
    (is (not (str/includes? bar "href=\"/events\"")))
    (is (= 3 (count (re-seq #"<a " bar))))
    (is (not (str/includes? bar "/members/")))
    (is (not (str/includes? bar ">Profile<")))))

(deftest bottom-tab-bar-adds-admin-for-admins
  (let [bar (tab-bar-html (render anonymous-user {:admin? true}))]
    (is (str/includes? bar "href=\"/learn/admin\""))
    (is (= 4 (count (re-seq #"<a " bar))))))

(deftest active-item-follows-the-path
  (is (= ["/about" "/about"] (active-hrefs (render anonymous-user {:path "/about"}))))
  (is (= ["/learn" "/learn"] (active-hrefs (render anonymous-user {:path "/learn"}))))
  (is (= ["/learn/admin" "/learn/admin"]
         (active-hrefs (render anonymous-user {:path "/learn/admin" :admin? true})))))

(deftest toast-is-driven-by-notification-signals
  (let [html (render anonymous-user)]
    (is (str/includes? html "data-class:hidden=\"!$notification-visible\""))
    (is (str/includes? html "data-text=\"$notification-text\""))))

(deftest footer-shows-the-current-year
  (let [html (render anonymous-user)]
    (is (str/includes? html (str "© " (java.time.Year/now))))))

(deftest new-shell-pages-open-exactly-one-live-connection
  (let [html (render anonymous-user)]
    (is (= 1 (count (re-seq #"/live-sse" html))))
    (is (re-find #"data-init=\"@get\([^)]*/live-sse[^)]*\)\"" html))))

(deftest old-page-shell-is-deleted
  (doseq [var-name ['main-layout 'app-container 'history-js]]
    (is (nil? (ns-resolve 'galt.core.views.layout var-name)))))
