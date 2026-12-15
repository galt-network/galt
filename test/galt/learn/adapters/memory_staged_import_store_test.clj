(ns galt.learn.adapters.memory-staged-import-store-test
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing]]
            [galt.learn.adapters.memory-staged-import-store :as memory-store]
            [galt.learn.domain.staged-import-store :as store])
  (:import (java.nio.file Files)
           (java.time Duration Instant)))

(defn- temp-root []
  (str (Files/createTempDirectory "galt-staged-test" (make-array java.nio.file.attribute.FileAttribute 0))))

(defn- new-store
  ([root clock]
   (new-store root clock (atom 0)))
  ([root clock counter]
   (memory-store/new-memory-staged-import-store
    {:root root
     :clock clock
     :periodic? false
     :token-fn (fn []
                 (str "token-" (swap! counter inc)))})))

(defn- stage-data
  []
  {:kind :lesson
   :values {:title "Sound Money" :slug "sound-money"}
   :warnings ["a warning"]
   :files {:thumbnail {:path "assets/thumb.png"
                       :filename "thumb.png"
                       :content-type "image/png"
                       :size 5
                       :bytes (.getBytes "image" "UTF-8")}}})

(deftest create-find-and-preview-stage-files
  (let [root (temp-root)
        clock (atom (Instant/parse "2026-12-15T10:00:00Z"))
        s (new-store root #(deref clock))
        user-id (random-uuid)
        stage (store/create-stage! s user-id (stage-data))
        token (:token stage)]
    (try
      (is (string? token))
      (is (>= (count token) 7))
      (is (= user-id (:user-id stage)))
      (is (= (Instant/parse "2026-12-15T11:00:00Z") (:expires-at stage)))
      (is (= :lesson (:kind stage)))
      (let [found (store/find-stage s token user-id)]
        (is (= token (:token found)))
        (is (.isFile ^java.io.File (get-in found [:files :thumbnail :tempfile])))
        (is (= "image" (slurp (get-in found [:files :thumbnail :tempfile])))))
      (is (nil? (store/find-stage s token (random-uuid))))
      (is (nil? (store/find-stage s "missing" user-id)))
      (finally (store/close! s)))))

(deftest expiry-removes-stage-and-files
  (let [root (temp-root)
        clock (atom (Instant/parse "2026-12-15T10:00:00Z"))
        s (new-store root #(deref clock))
        user-id (random-uuid)
        stage (store/create-stage! s user-id (stage-data))
        dir (io/file root (:token stage))]
    (try
      (is (.isDirectory dir))
      (reset! clock (Instant/parse "2026-12-15T11:00:01Z"))
      (is (nil? (store/find-stage s (:token stage) user-id)))
      (is (not (.exists dir)))
      (is (nil? (store/claim-stage! s (:token stage) user-id)))
      (finally (store/close! s)))))

(deftest purge-expired-removes-only-expired-stages
  (let [root (temp-root)
        clock (atom (Instant/parse "2026-12-15T10:00:00Z"))
        s (new-store root #(deref clock))
        user-id (random-uuid)
        first-stage (store/create-stage! s user-id (stage-data))
        _ (reset! clock (Instant/parse "2026-12-15T10:30:00Z"))
        second-stage (store/create-stage! s user-id (stage-data))]
    (try
      (reset! clock (Instant/parse "2026-12-15T11:00:01Z"))
      (is (= 1 (store/purge-expired! s)))
      (is (nil? (store/find-stage s (:token first-stage) user-id)))
      (is (some? (store/find-stage s (:token second-stage) user-id)))
      (is (not (.exists (io/file root (:token first-stage)))))
      (is (.exists (io/file root (:token second-stage))))
      (finally (store/close! s)))))

(deftest claim-is-single-use-and-atomic
  (let [root (temp-root)
        clock (atom (Instant/parse "2026-12-15T10:00:00Z"))
        s (new-store root #(deref clock))
        user-id (random-uuid)
        stage (store/create-stage! s user-id (stage-data))
        results (atom [])
        threads (doall
                 (for [_ (range 8)]
                   (future
                     (swap! results conj (store/claim-stage! s (:token stage) user-id)))))]
    (try
      (doseq [t threads] @t)
      (is (= 1 (count (remove nil? @results))))
      (is (nil? (store/claim-stage! s (:token stage) user-id)))
      (is (nil? (store/find-stage s (:token stage) user-id)))
      (is (.exists (io/file root (:token stage) "thumbnail")))
      (let [claimed (first (remove nil? @results))]
        (store/delete-stage-files! s claimed)
        (is (not (.exists (io/file root (:token stage))))))
      (finally (store/close! s)))))

(deftest restore-keeps-stage-retryable
  (let [root (temp-root)
        clock (atom (Instant/parse "2026-12-15T10:00:00Z"))
        s (new-store root #(deref clock))
        user-id (random-uuid)
        stage (store/create-stage! s user-id (stage-data))
        claimed (store/claim-stage! s (:token stage) user-id)]
    (try
      (is (nil? (store/find-stage s (:token stage) user-id)))
      (store/restore-stage! s claimed)
      (is (= (:token stage) (:token (store/find-stage s (:token stage) user-id))))
      (finally (store/close! s)))))

(deftest discard-removes-only-the-owners-stage
  (let [root (temp-root)
        clock (atom (Instant/parse "2026-12-15T10:00:00Z"))
        s (new-store root #(deref clock))
        user-id (random-uuid)
        other-id (random-uuid)
        stage (store/create-stage! s user-id (stage-data))]
    (try
      (is (nil? (store/discard-stage! s (:token stage) other-id)))
      (is (some? (store/find-stage s (:token stage) user-id)))
      (is (some? (store/discard-stage! s (:token stage) user-id)))
      (is (nil? (store/find-stage s (:token stage) user-id)))
      (is (not (.exists (io/file root (:token stage)))))
      (finally (store/close! s)))))

(deftest close-purges-all-staged-files
  (let [root (temp-root)
        clock (atom (Instant/parse "2026-12-15T10:00:00Z"))
        s (new-store root #(deref clock))
        user-id (random-uuid)
        stage (store/create-stage! s user-id (stage-data))]
    (is (.exists (io/file root (:token stage))))
    (store/close! s)
    (is (not (.exists (io/file root (:token stage)))))
    (is (nil? (store/find-stage s (:token stage) user-id)))))

(deftest tokens-are-unguessable-url-safe-and-unique
  (let [root (temp-root)
        s (memory-store/new-memory-staged-import-store
           {:root root
            :clock #(Instant/parse "2026-12-15T10:00:00Z")
            :periodic? false})
        user-id (random-uuid)]
    (try
      (let [tokens (repeatedly 20 #(:token (store/create-stage! s user-id (stage-data))))]
        (is (= 20 (count (set tokens))))
        (is (every? #(>= (count %) 40) tokens))
        (is (every? #(re-matches #"[A-Za-z0-9_-]+" %) tokens)))
      (finally (store/close! s)))))
