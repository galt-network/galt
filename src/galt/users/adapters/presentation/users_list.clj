(ns galt.users.adapters.presentation.users-list
  (:require
   [galt.core.infrastructure.web.helpers :refer [render-html]]
   [galt.core.views.datastar-helpers :refer [d*-backend-action js-literal]]))

(defn group-tags
  [groups]
  (let [tags (map (fn [g] [:a {:href (:href g)} [:span.tag (:name g)]]) groups)
        groups-to-show 4
        remaining-count (- (count tags) groups-to-show)
        more-text (str "And " remaining-count " more...")]
    (if (> (count tags) groups-to-show)
      (conj [:div.tags] (take groups-to-show tags) [:span.tag more-text])
      [:div.tags tags])))

(defn panel-item [user]
  [:div.panel-block.is-block.panel-block-custom
   [:div.columns
    [:div.column.is-half
     [:a
      {:href (:link-to-profile user)}
      (:name user)]]
    [:div.column (group-tags (:groups user))]]])

(defn profile-popup
  [user]
  [:div.is-flex.is-centered
   [:a {:target "_blank" :href (:link-to-profile user)}
    [:h1.title.is-4 (:name user)]
    [:img.image.is-96x96 {:style {:margin "auto"} :src (:avatar user)}]]])

(defn users-map
  [model]
  [:div
   [:div
    {:id "map"
     :style {:height "400px"}
     :data-signals:locations (js-literal
                               (map (fn [user]
                                      [(get-in user [:location :latitude])
                                       (get-in user [:location :longitude])
                                       (render-html (profile-popup user))])
                                    (:users model)))
     :data-init__delay.500ms "if (window.galtAddMarkers) { galtAddMarkers($locations) }"
     }]])

(defn search-results
  [model]
  (map panel-item (:users model)))

(defn panel-tab
  [tab]
  [:a {:class (when (:active? tab) "is-active") :href (:href tab)} (:name tab)])

(defn present
  [model]
  [:div
   [:nav.panel
   ; [:p.panel-heading "Find users"]
   [:div.panel-block
    [:div.field.has-addons
     [:p {:class [:control :has-icons-left]}
      [:input.input.is-fullwidth {:placeholder "Search"
                                  :name "query"
                                  :data-bind "query"
                                  :data-on:keyup "evt.keyCode === 13 && @get('/users')"
                                  :data-signals (:initial-signals model)
                                  ; :data-on:keyup__debounce.500ms "@get('/users')"
                                  }]
      [:span {:class "icon is-left"}
       [:i {:class "fas fa-search" :aria-hidden "true"}]]]
     [:p.control [:button.button.is-primary {:data-on:click (d*-backend-action "/users")} "Search"]]]]
   [:p.panel-tabs (map panel-tab (:tabs model))]
   (case (:active-tab model)
     :nearby (users-map model)
     [:div#search-results (search-results model)])
   [:div {:data-on-intersect "@get('/users?patch-mode=append')"}]]])
