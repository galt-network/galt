(ns user
  (:require
    [clj-reload.core :as reload]
    [galt.core.infrastructure.db-migrations :as db-migrations]
    [donut.system :as ds]
    [galt.core.system :as system]
    [galt.main :as main]
    ))

(alter-var-root #'*warn-on-reflection* (constantly true))

(reload/init
  {:no-reload '#{user}})

(defn go! []
  (reload/reload))

(defn start-system-with-admin-pub-key
  [pub-key]
  (main/stop-system!)
  (main/start-system!
    (ds/system :base
      {[:env] (update (system/get-config "config/dev-galt.edn")
                      :learn-admin-pubkeys
                      conj pub-key)})))
(comment
  (go!)
  (galt.main/start-system! :dev)

  (start-system-with-admin-pub-key "0200a3eb8f073bd7bfb3907292808c0c1369be802fee435d09e7954cbe6afda75c")
  (galt.main/start-system! :local)
  (galt.main/stop-system!)

  (db-migrations/migrate!)
  (require '[sci.nrepl.browser-server :as nrepl])
  (nrepl/start! {:nrepl-port 1339 :websocket-port 1340})

  (keys @galt.main/running-system)
  (deref galt.main/running-system)
  (require '[galt.members.domain.user-repository :refer [list-users]])
  (require '[galt.members.adapters.db-user-repository :refer [new-db-user-repository]])
  (require '[clj-uuid])

  (list-users
    (new-db-user-repository (get-in @galt.main/running-system [:donut.system/instances :storage :db])))
  *e)
