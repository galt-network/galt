(ns galt.core.adapters.handlers-test
  (:require
    [clojure.test :refer [deftest is testing]]
    [ring.mock.request :as mock]
    [galt.core.adapters.handlers :as handlers]
    [galt.core.adapters.sse-helpers :as sse]
    [galt.core.infrastructure.asset-stores :as asset-stores]))

(defn- disk-deps [upload-stub]
  {:file-storage (asset-stores/new-file-storage
                   {:type :disk
                    :storage-root (str (System/getProperty "java.io.tmpdir") "/galt-handlers-test")
                    :root-url "http://localhost:8081"})
   :upload-asset-use-case upload-stub})

(deftest store-file-success
  (testing "returns 201 with asset url for a successful upload"
    (let [deps (disk-deps (fn [_command] [:ok {:key "public/abc.png"} nil]))
          req (-> (mock/request :post "/files")
                  (assoc :multipart-params {"uploaded-file" {:filename "a.png"
                                                             :content-type "image/png"
                                                             :size 10
                                                             :tempfile (java.io.File. "/tmp/a.png")}}))
          res (handlers/store-file deps req)]
      (is (= 201 (:status res)))
      (is (= "http://localhost:8081/files/public/abc.png" (:body res))))))

(deftest store-file-validation-error
  (testing "returns 400 with errors for an invalid upload"
    (let [deps (disk-deps (fn [_command] [:error nil ["File too large (max 10 MB)"]]))
          req (-> (mock/request :post "/files")
                  (assoc :multipart-params {"uploaded-file" {:filename "big.mp4"
                                                             :content-type "video/mp4"
                                                             :size 100000000000
                                                             :tempfile (java.io.File. "/tmp/big.mp4")}}))
          res (handlers/store-file deps req)]
      (is (= 400 (:status res)))
      (is (= {:errors ["File too large (max 10 MB)"]} (:body res))))))

(defn- capture-sse
  [_req send-callback]
  (let [sent (atom [])]
    (send-callback (fn [& args] (swap! sent conj (vec args))))
    {:status 200 :body @sent}))

(defn- upload-signals
  [params]
  (let [deps (disk-deps (fn [_command] [:ok {:key "public/abc.png"} nil]))
        req (-> (mock/request :post "/files")
                (mock/header "datastar-request" "true")
                (assoc :params params)
                (assoc :multipart-params {"uploaded-file" {:filename "a.png"
                                                           :content-type "image/png"
                                                           :size 10
                                                           :tempfile (java.io.File. "/tmp/a.png")}}))]
    (with-redefs [sse/with-sse capture-sse]
      (-> (handlers/store-file deps req) :body first second))))

(deftest store-file-signal-name
  (testing "the as query parameter names the signal"
    (is (= {:thumbnailUrl "http://localhost:8081/files/public/abc.png"}
           (upload-signals {:as "thumbnailUrl"})))
    (is (= {:videoUrl "http://localhost:8081/files/public/abc.png"}
           (upload-signals {:as "videoUrl"}))))
  (testing "the default signal is used when as is absent"
    (is (= {:uploaded-url "http://localhost:8081/files/public/abc.png"}
           (upload-signals {}))))
  (testing "unsafe as values fall back to the default signal"
    (doseq [as ["thumbnail-url" "thumbnailUrl;" "9lives" "<script>" ""]]
      (is (= {:uploaded-url "http://localhost:8081/files/public/abc.png"}
             (upload-signals {:as as}))
          (str "as=" as)))))
