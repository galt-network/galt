(ns galt.payments.adapters.presentation.new-payment
  (:require
   [galt.core.views.components :refer [errors-list]]
   [galt.core.views.datastar-helpers :refer [d*-backend-action]]
   [galt.core.adapters.qr-code :refer [qr-code-img]]
   [galt.shared.translation :as translation]))

(defn show-invoice-payable
  [{:keys [translator locale] :as model}]
  (let [t (translation/translator-fn translator locale)]
    [:div#payment-container
     [:h1.title.is-2 (t :payments/scan-qr)]
     (qr-code-img (:invoice-url model))
     [:pre (str model)]
     [:input {:type "text" :data-bind "payment-status"}]]))

(defn show-invoice-paid
  [{:keys [translator locale] :as model}]
  (let [t (translation/translator-fn translator locale)]
    [:div#payment-container
     [:h1.title.is-1 (t :payments/invoice-paid)]
     [:a.button {:href (:return-to model)} (t :payments/return-previous)]]))

(defn show-invoice-expired
  [{:keys [translator locale]}]
  (let [t (translation/translator-fn translator locale)]
    [:div#payment-container
     [:h1.title.is-1 (t :payments/invoice-expired)]]))

(defn payment-container
  [{:keys [translator locale] :as model}]
  (let [t (translation/translator-fn translator locale)]
    [:div#payment-container
      (case (:invoice-status model)
        "created" (show-invoice-payable model)
        "unpaid" (show-invoice-payable model)
        "expired" (show-invoice-expired model)
        "paid" (show-invoice-paid model)
        :error (errors-list (t :payments/invoice-error) (:message model)))]))

(defn refetch-action
  [return-to]
  (if return-to
    (d*-backend-action "/payments/new" :get {:return-to return-to})
    "@get('/payments/new')"))

(defn present
  [{:keys [datastar-action return-to] :as model}]
  [:div {:data-init datastar-action
         :data-on-signal-patch (refetch-action return-to)}
   (payment-container model)])
