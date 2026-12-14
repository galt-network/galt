(ns galt.posts.adapters.presentation.show-post
  (:require
   [galt.core.adapters.presentation-helpers :refer [render-markdown]]
   [galt.shared.translation :as translation]))

(defn present
  [{:keys [post comment-action edit-href translator locale]}]
  (let [t (translation/translator-fn translator locale)]
    [:div
     (when edit-href [:a.button {:href edit-href} (t :posts/edit)])
     [:h1.title.is-2 (:title post)]
     [:div {:class "content"} (render-markdown (:content post))]
     [:div#comments {:data-init comment-action}]]))
