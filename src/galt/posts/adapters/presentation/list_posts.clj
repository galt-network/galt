(ns galt.posts.adapters.presentation.list-posts
  (:require
    [galt.core.adapters.time-helpers :as th]
    [galt.shared.translation :as translation]))

(defn post-card
  [{:keys [translator locale] :as post}]
  (let [t (translation/translator-fn translator locale)]
    [:article.media
     [:div.media-content
      [:div.columns.is-vcentered
       [:div.column.is-narrow
        [:figure.image.is-48x48
         [:img {:src (or (:author-avatar post) "https://bulma.io/assets/images/placeholders/96x96.png")
                :alt (t :posts/author-alt)}]]]
       [:div.column
        [:span.title.is-4 [:a {:href (:post-link post)} (:title post)]]]]
      [:div.tags.are-medium.mx-3
       [:span.tag
        [:i.fas.fa-clock {:style {:margin-right "0.5em"}}]
        (th/long-format-with-time (:publish-at post))]]
      [:div.mx-3
       (t :posts/by) [:a {:href (str "/users/" (:author-id post))} (:author post)]]]]))

(defn present
  [{:keys [translator locale] :as model}]
  (let [t (translation/translator-fn translator locale)]
    [:div
     [:div.level
      [:div.level-left
       [:div.level-item
        [:div.field
         [:label.label (t :posts/date-range)]
         [:div.control
          [:div.select
           [:select {:name "period" :data-on:change "$offset = 0; @get('/posts?patch-mode=inner')" :data-bind "period"}
            [:option {:value "today"} (t :posts/period-today)]
            [:option {:value "this-week"} (t :posts/period-this-week)]
            [:option {:value "this-month" :selected true} (t :posts/period-this-month)]
            [:option {:value "this-year"} (t :posts/period-this-year)]
            [:option {:value "all"} (t :posts/period-all)]]]]]]]
      [:div.level-right
       [:div.level-item
        [:a.button {:href (:new-post-href model)}
         [:span.icon [:i.fas.fa-calendar]]
         [:span (t :posts/new-post)]]]]]
     [:div {:id "post-cards" :data-signals (:initial-signals model)}
      (map #(post-card (assoc % :translator translator :locale locale)) (:posts model))]
     [:div {:data-on-intersect "@get('/posts?patch-mode=append')"}]]))
