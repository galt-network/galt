(ns app.handlers
  (:require [starfederation.datastar.clojure.api :as d*]
            [starfederation.datastar.clojure.adapter.http-kit :as hk]
            [app.page :as page]))

(defn hello [request]
  (hk/->sse-response request
    {hk/on-open
     (fn [sse]
       (d*/with-open-sse sse
         (d*/patch-elements!
          sse
          (page/render [:p {:id "hello"} "Hello, world!"]))))}))
