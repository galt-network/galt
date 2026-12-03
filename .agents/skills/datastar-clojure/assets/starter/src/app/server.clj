(ns app.server
  (:require [org.httpkit.server :as http]
            [app.handlers :as handlers]
            [app.page :as page]))

(defn app [request]
  (case (:uri request)
    "/"      {:status 200
              :headers {"Content-Type" "text/html; charset=utf-8"}
              :body (page/index)}
    "/hello" (handlers/hello request)
    {:status 404
     :headers {"Content-Type" "text/plain"}
     :body "Not found"}))

(defn -main [& _]
  (http/run-server app {:port 8080})
  (println "http://localhost:8080"))
