(ns galt.core.views.layout)

(def item-icons
  {:profile [:fa :fa-user-o]
   :invitations [:fa :fa-envelope-open-text]
   :logout [:fa :fa-right-from-bracket]
   :login [:fa :fa-right-to-bracket]})

(defn navbar-item
  [item]
  (let [icon-classes (item-icons (:id item))
        datastar-props (select-keys item [:data-on:click])
        class-props {:class (if (:selected? item) [:is-selected] [])}
        link-props {:href (:href item)}]
    [:a.navbar-item
     (merge datastar-props link-props class-props)
     (when icon-classes [:span.icon.is-small [:i {:class icon-classes}]])
     (:title item)]))

(defn navbar
  [model]
  [:nav.navbar {:id :navbar :role "navigation" :aria-label "main navigation" :style {:margin-bottom "2rem"}}
   [:div.navbar-brand
    [:a.navbar-item {:href "/"} "GALT"]
    [:a.navbar-burger {:role "button"
                       :aria-label "menu"
                       :aria-expanded "false"
                       :data-class:is-active "$navbar-open"
                       :data-on:click "$navbar-open = !$navbar-open"}
     [:span {:aria-hidden "true"}]
     [:span {:aria-hidden "true"}]
     [:span {:aria-hidden "true"}]
     [:span {:aria-hidden "true"}]]]
   [:div.navbar-menu {:data-class:is-active "$navbar-open"}
    (into [:div.navbar-start] (map navbar-item (:items model)))
    [:div.navbar-end
     [:div.navbar-item {:class [:has-dropdown :is-hoverable]}
      [:a.navbar-link {:href (-> model :user :href)}
       [:figure.image.is-32x32
        [:img {:src (-> model :user :avatar)}]] (-> model :user :name)]
      (into [:div.navbar-dropdown.is-right] (map navbar-item (:dropdown model)))]]]])

(defn content
  [hiccup]
  [:div.container {:id :content} hiccup])
