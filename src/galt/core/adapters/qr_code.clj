(ns galt.core.adapters.qr-code
  (:require
   [clj.qrgen])
  (:import
   [java.util Base64]))

(defn png-bytes
  "QR code PNG for the given content."
  [content]
  (clj.qrgen/as-bytes (clj.qrgen/from content :size [400 400])))

(defn qr-png
  "Data URL of a QR code PNG for the given content."
  [content]
  (str "data:image/png;base64,"
       (.encodeToString (Base64/getEncoder) (png-bytes content))))

(defn qr-code-img
  [lnurl]
  [:div
   [:div {:class "is-flex is-justify-content-center"}
    [:figure.image
     [:a {:href (str "lightning:" lnurl)}
      [:img {:src (qr-png lnurl)}]]]]
   [:div.control.has-icons-right
    [:input {:type :text
             :class [:input]
             :value lnurl
             :size 50
             :read-only true
             :onclick "galt.copyInputToClipboard(this)"}]
    [:span {:class [:icon :is-small :is-right]}
     [:i.far.fa-clipboard ]]]])
