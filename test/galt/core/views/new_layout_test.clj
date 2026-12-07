(ns galt.core.views.new-layout-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [galt.core.infrastructure.web.helpers :as web-helpers]
            [galt.core.views.new-layout :as new-layout]))

(def ^:private anonymous-user
  {:name "Login" :avatar "/assets/images/profile-user-account.svg" :href "/members/login"})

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

(deftest navigation-links-only-to-existing-pages
  (let [html (render anonymous-user)
        tags (re-seq #"<a [^>]*>" html)
        tag-for (fn [href]
                  (some #(when (str/includes? % (str "href=\"" href "\"")) %) tags))]
    (doseq [href ["/" "/connect" "/learn" "/events" "/about" "/members/login"]]
      (is (string? (tag-for href))))
    (is (str/includes? (tag-for "/learn") "aria-current=\"page\""))
    (is (not (str/includes? (tag-for "/connect") "aria-current")))))

(deftest chrome-uses-the-widescreen-container
  (let [html (render anonymous-user)]
    (is (= 3 (count (re-seq #"max-w-\[1440px\]" html))))
    (is (not (str/includes? html "max-w-7xl")))
    (is (= 3 (count (re-seq #"px-6 lg:px-12" html))))))

(deftest member-sees-name-and-profile-link
  (let [html (render {:name "Alice" :avatar "/a.png" :href "/members/profile/me"})]
    (is (str/includes? html "Alice"))
    (is (str/includes? html "href=\"/members/profile/me\""))))

(deftest bottom-tab-bar-lists-main-navigation
  (let [bar (tab-bar-html (render anonymous-user))]
    (doseq [href ["/connect" "/learn" "/events" "/about"]]
      (is (str/includes? bar (str "href=\"" href "\""))))
    (is (= 4 (count (re-seq #"<a " bar))))
    (is (not (str/includes? bar "/members/")))
    (is (not (str/includes? bar ">Profile<")))))

(deftest bottom-tab-bar-adds-admin-for-admins
  (let [bar (tab-bar-html (render anonymous-user {:admin? true}))]
    (is (str/includes? bar "href=\"/learn/admin\""))
    (is (= 5 (count (re-seq #"<a " bar))))))

(deftest active-item-follows-the-path
  (is (= ["/about" "/about"] (active-hrefs (render anonymous-user {:path "/about"}))))
  (is (= ["/learn" "/learn"] (active-hrefs (render anonymous-user {:path "/learn"}))))
  (is (= ["/learn/admin" "/learn/admin"]
         (active-hrefs (render anonymous-user {:path "/learn/admin" :admin? true})))))

(deftest toast-is-driven-by-notification-signals
  (let [html (render anonymous-user)]
    (is (str/includes? html "data-class:hidden=\"!$notification-visible\""))
    (is (str/includes? html "data-text=\"$notification-text\""))))
