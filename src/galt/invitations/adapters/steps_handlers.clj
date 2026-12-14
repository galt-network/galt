(ns galt.invitations.adapters.steps-handlers
  (:require
   [galt.core.adapters.url-helpers :refer [add-query-params]]
   [galt.invitations.adapters.presentation.steps :as steps]
   [galt.shared.translation :as translation]))

(def ^:private step->label-key
  {:invitations.steps/start :invitations/step-start
   :invitations.steps/login :invitations/step-login
   :invitations.steps/payment :invitations/step-payment
   :invitations.steps/complete :invitations/step-complete})

(defn steps-model
  ([current-step href-for-step]
   (steps-model nil nil current-step href-for-step))
  ([translator locale current-step href-for-step]
   (let [t (translation/translator-fn translator locale)
         step-names [:start :login :payment :complete]
         route-name-base :invitations.steps
         step-route-names (map (fn [step] (keyword (name route-name-base) (name step))) step-names)
         ->step (fn [route-name] {:name (t (get step->label-key route-name))
                                  :active? (= current-step route-name)
                                  :href (href-for-step route-name)})]
     (map ->step step-route-names))))

(defn href-for-step [link-gen id step]
  (link-gen step {:id id}))

(defn steps
  [{:keys [render layout link-for-route translator]} req]
  (let [invitation-id (get-in req [:path-params :id])
        steps (steps-model translator (:locale req) :invitations.steps/start
                           (partial href-for-step link-for-route invitation-id))]
    {:status 200 :body (render (layout (steps/steps-progress steps) req))}))

(defn show-start
  [{:keys [render layout link-for-route translator]} req]
  (let [invitation-id (get-in req [:path-params :id])
        locale (:locale req)
        href-for-step (partial href-for-step link-for-route invitation-id)
        steps (steps-model translator locale :invitations.steps/start href-for-step)
        model {:steps steps
               :next-step (href-for-step :invitations.steps/login)
               :translator translator
               :locale locale}]
    {:status 200 :body (render (layout (steps/start model) req))}))

(defn show-login
  [{:keys [link-for-route]} req]
  (let [payment (href-for-step link-for-route (get-in req [:path-params :id]) :invitations.steps/payment)]
    {:status 302
     :headers {"Location" (if (get-in req [:session :user-id])
                            payment
                            (add-query-params "/login/lightning" {:return_to payment}))}}))

(defn show-payment
  [{:keys [layout render]} req]
  (let [model {}]
   {:status 200 :body (render (layout (steps/payment model) req))}))

(defn show-complete
  [{:keys [translator]} req]
  {:status 200 :body (translation/translate translator (:locale req) :invitations/step-complete)})
