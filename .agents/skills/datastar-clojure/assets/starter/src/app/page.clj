(ns app.page
  (:require [hiccup2.core :as h]))

(defn render [hiccup]
  (str (h/html hiccup)))

(defn index []
  (render
   [:html
    [:head
     [:meta {:charset "utf-8"}]
     [:title "Datastar + Clojure"]
     [:script {:type "module"
               :src "https://cdn.jsdelivr.net/gh/starfederation/datastar@v1.0.5/bundles/datastar.js"}]]
    [:body
     [:h1 "Datastar hello"]
     [:button {:data-on:click "@get('/hello')"} "Say hello"]
     [:p {:id "hello"}]]]))
