(ns galt.posts.adapters.presentation.new-post
  (:require
    [galt.core.views.components :refer [errors-list]]
    [galt.shared.translation :as translation]))

(defn present
  [{:keys [post translator locale] :as model}]
  (let [t (translation/translator-fn translator locale)
        errors (some->> (:errors model)
                        (mapv #(translation/translate-error translator locale %)))]
    [:div
     (when (seq errors) (errors-list (t :posts/update-error) errors))
     [:form {:method "POST" :action (:form-action model)}
      [:input {:type "hidden" :name "_method" :value (:form-method model)}]
      [:input {:type "hidden" :name "target-type" :value (:target-type post)}]
      [:input {:type "hidden" :name "target-id" :value (:target-id post)}]
      [:div.field
       [:label.label (t :posts/title)]
       [:div.control
        [:input.input {:name "title" :value (:title post)}]]]
      [:div.field
       [:label.label (t :posts/content)]
       [:div.control
        [:textarea.textarea {:name "content" :rows 20} (:content post)]]
       [:p.help (t :posts/markdown-help)]]
      [:div.field
       [:div.control
        [:button.button.is-primary (t :posts/save)]]]]]))
