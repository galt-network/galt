(ns galt.invitations.adapters.steps-handlers
  (:require
   [clojure.string :as str]
   [galt.core.adapters.link-generator :refer [link-for-route]]
   [galt.core.adapters.url-helpers :refer [add-query-params]]
   [galt.invitations.adapters.presentation.steps :as steps]))

(defn steps-model [current-step href-for-step]
  (let [step-names [:start :login :payment :complete]
        route-name-base :invitations.steps
        step-route-names (map (fn [step] (keyword (name route-name-base) (name step))) step-names)
        ->step (fn [route-name] {:name (str/capitalize (name route-name))
                                 :active? (= current-step route-name)
                                 :href (href-for-step route-name)})]
    (map ->step step-route-names)))

(defn href-for-step [link-gen id step]
  (link-gen step {:id id}))

(defn steps
  [{:keys [render layout link-for-route]} req]
  (let [invitation-id (get-in req [:path-params :id])
        steps (steps-model :invitations.steps/start (partial href-for-step link-for-route invitation-id))]
    {:status 200 :body (-> steps steps/steps-progress layout render)}))

(defn show-start
  [{:keys [render layout link-for-route]} req]
  (let [invitation-id (get-in req [:path-params :id])
        href-for-step (partial href-for-step link-for-route invitation-id)
        steps (steps-model :invitations.steps/start href-for-step)
        model {:steps steps
               :next-step (href-for-step :invitations.steps/login)}]
    {:status 200 :body (-> model steps/start layout render)}))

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
   {:status 200 :body (-> model steps/payment layout render)}))

(defn show-complete
  [deps req]
  {:status 200 :body "Complete"})
