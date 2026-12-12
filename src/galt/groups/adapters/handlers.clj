(ns galt.groups.adapters.handlers
  (:require
    [clojure.string :as str]
    [galt.core.adapters.number-helpers :refer [->int]]
   [galt.core.adapters.sse-helpers :refer [with-sse]] ; List-groups deps
   [galt.core.adapters.time-helpers :as time-helpers]
   [galt.core.adapters.url-helpers :refer [add-query-params]]
   [galt.core.infrastructure.web.helpers :refer [get-signals]]
   [galt.core.views.datastar-helpers :refer [d*-backend-action]]
   [galt.groups.adapters.presentation :as group-presentation]
   [galt.groups.adapters.presentation.list-groups :as presentation.list-groups]
   [galt.groups.adapters.presentation.show-group :as presentation.show-group]
   [galt.groups.adapters.views :as views]
   [galt.locations.domain.location-repository :as lr]
   [ring.util.http-status :as http-status]
   [starfederation.datastar.clojure.api :as d*]))

(defn scittle-tag
  [file-name]
  [:script {:type "application/x-scittle" :src (str "/assets/scittle/" file-name)}])

(def head-tags-for-maps
  [[:link {:rel "stylesheet"
           :href "https://unpkg.com/leaflet@2.0.0-alpha.1/dist/leaflet.css"}]
   [:script {:src "https://unpkg.com/leaflet@2.0.0-alpha.1/dist/leaflet-global.js"}]
   (scittle-tag "geocoding-map.cljs")])

(defn new-group
  [{:keys [render layout location-repo content new-group-use-case link-for-route]} req]
  (let [countries (lr/all-countries location-repo) ; TODO move this to locations UI & handler
        model {:form {:action-name "Create"
                      :action-method :post
                      :action-target (link-for-route :groups)}
               :countries countries
               :group {}}
        [status result] (new-group-use-case {:user-id (get-in req [:session :user-id])})]
    (case status
      :ok {:status 200 :body (render (layout {:content (views/new-group model)
                                              :head-tags head-tags-for-maps}))}
      :error {:status 403 :body (-> (views/error-messages [result]) content layout render)})))

(defn- ->double
  [s]
  (when-not (str/blank? s) (parse-double s)))

(defn- location-params
  [params]
  (let [city-name (:location-name params)]
    {:latitude (->double (:latitude params))
     :longitude (->double (:longitude params))
     :name (if (str/blank? city-name) (:country-code params) city-name)
     :country-code (:country-code params)
     :city-id (->int (:city-id params))}))

; TODO add spec for deps (to have repo key with correct type)
(defn create-group
  [{:keys [render layout content add-group-use-case asset-key] :as deps} req]
  (let [params (get req :params)
        group-creation {:founder-id (get-in req [:session :user-id])
                        :name (:group-name params)
                        :avatar (asset-key (:uploaded-url params))
                        :description (:group-description params)
                        :location (location-params params)}
        [status group errors] (add-group-use-case group-creation)]
    (case status
      :ok {:status 303 :headers {"Location" ((:link-for-route deps) :groups/by-id {:id (:id group)})}}
      :error {:status 400
              :body (-> (views/error-messages errors)
                        content
                        layout
                        render)})))

(defn edit-group
  [{:keys [edit-group-use-case location-repo content render layout asset-url link-for-route]} req]
  (let [group-id (parse-uuid (get-in req [:path-params :id]))
        logged-in-user-id (get-in req [:session :user-id])
        [status result] (edit-group-use-case {:group-id group-id :editor-id logged-in-user-id})
        result (if result
                 (update result :avatar #(group-presentation/group-avatar-url asset-url %))
                 result)
        location (lr/find-location-by-id location-repo (:location-id result))
        delete-url (link-for-route :groups/by-id {:id group-id})
        model {:group result
               :location location
               :countries (lr/all-countries location-repo) ; TODO shouldn't pass this, refactor to locations
               :form
               {:action-name "Save"
                :action-method "PUT"
                :action-target (link-for-route :groups/by-id {:id group-id})
                :delete-action (d*-backend-action delete-url :delete)}}]
    (if (= status :ok)
      {:status 200 :body (render (layout {:content (views/edit-group model)
                                          :head-tags head-tags-for-maps}))}
      {:status 401 :body (render (layout (content (views/error-messages [(:message result)]))))})))

(defn update-group
  [{:keys [update-group-use-case link-for-route asset-key render layout content]} req]
  (let [params (get req :params)
        command {:editor-id (get-in req [:session :user-id])
                 :group {:id (parse-uuid (get-in req [:path-params :id]))
                         :name (:group-name params)
                         :description (:group-description params)
                         :avatar (asset-key (:uploaded-url params))}
                 :location (location-params params)}
        [status result] (update-group-use-case command)]
    (if (= :ok status)
      {:status 303 :headers {"Location" (link-for-route :groups/by-id {:id (:id result)})}}
      {:status 403 :body (-> (views/error-messages [(:message result)]) content layout render)})))

(defn delete-group
  [{:keys [delete-group-use-case]} req]
  (let [group-id (parse-uuid (get-in req [:path-params :id]))
        logged-in-user-id (get-in req [:session :user-id])]
    (delete-group-use-case {:deletor-id logged-in-user-id :group-id group-id})
    (with-sse req (fn [send!]
                    (send! :notification "Group successfully deleted")
                    (send! :js "window.location.href = 'https://dev.galt.is/groups'")))))

(defn add-group-links
  [deps group]
  (assoc group :group-link ((:link-for-route deps) :groups/by-id {:id (:id group)})))

(defn- group-rows
  [deps result]
  (->> (:groups result)
       (map (partial add-group-links deps) ,,,)
       (map (fn [g] (assoc g :location (get-in result [:locations (:id g)]))) ,,,)
       (map #(update % :avatar (:asset-url deps)) ,,,)))

(defn list-groups
  [{:keys [render list-groups-use-case layout] :as deps} req]
  (if (d*/datastar-request? req)
    (with-sse req
      (fn [send!]
        (let [signals (get-signals req)
              patch-mode (get-in req [:params :patch-mode])
              limit (if (= patch-mode "inner") 5 (get signals :limit 5))
              offset (if (= patch-mode "inner") 0 (get signals :offset 0))
              next-offset (+ limit offset)
              query-str (get signals :query "")
              command {:limit limit :offset offset :query query-str}
              [_status result] (list-groups-use-case command)
              model (group-rows deps result)]
          (send! :html (map presentation.list-groups/group-row model) {:selector "#group-rows"
                                                                       :patch-mode patch-mode})
          (send! :signals {:offset next-offset :limit limit}))))
    (let [limit 5
          offset 0
          [_status result] (list-groups-use-case {:query "" :limit limit :offset offset})
          model {:new-group-href ((:link-for-route deps) :groups/new)
                 :groups (group-rows deps result)
                 :location (:locations result)
                 :initial-signals "{offset: 5, limit: 5}"
                 :offset offset
                 :limit limit
                 }]
      {:status http-status/ok
       :body (-> model presentation.list-groups/present layout render)})))

(defn shorten
  [limit s]
  (if (> (count s) limit)
    (str (subs s 0 limit) "... (continues)")
    s))

(defn show-group
  [{:keys [layout render show-group-use-case] :as deps} req]
  (let [group-id (get-in req [:path-params :id])
        viewing-user-id (get-in req [:session :user-id])
        [_status result] (show-group-use-case {:viewing-user-id viewing-user-id
                                              :group-id (parse-uuid group-id)})
        users-to-show 3
        activity-content-to-show 300
        {:keys [group location users]} result
        model {:name (:name group)
               :description (:description group)
               :avatar (group-presentation/group-avatar-url (:asset-url deps) (:avatar group))
               :languages ["Spanish" "English"]
               :location-name (:name location)
               :latitude (:latitude location)
               :longitude (:longitude location)
               :founded-at (time-helpers/relative-with-short (:created-at group))
               :new-post-href (-> ((:link-for-route deps) :posts/new)
                                  (add-query-params ,,, {:target-id group-id :target-type "group"}))
               :users (take users-to-show
                              (map (fn [u] {:name (:name u)
                                            :href ((:link-for-route deps) :users/by-id {:id (:id u)})})
                                   users))
               :more-users? (> (count users) users-to-show)
               :more-users-message (str "And " (- (count users) users-to-show) " more")
               :activity (->> (:posts result)
                              (map (fn [p] (assoc p
                                                  :content (shorten activity-content-to-show (:content p))
                                                  :shortened? (> (count (:content p)) activity-content-to-show))) ,,,)
                              (map (fn [p] (assoc p :href ((:link-for-route deps) :posts/by-id {:id (:id p)}))) ,,,))}]
    {:status 200 :body (render (layout {:content (presentation.show-group/present model)
                                        :head-tags head-tags-for-maps}))}))
