(ns galt.learn.adapters.memory-staged-import-store
  (:require
    [clojure.java.io :as io]
    [galt.learn.domain.staged-import-store :as store])
  (:import
    (java.io File)
    (java.nio.file Files)
    (java.security SecureRandom)
    (java.time Instant)
    (java.util Base64)
    (java.util.concurrent Executors ThreadFactory TimeUnit)))

(def ^:private default-expiry-seconds (* 60 60))
(def ^:private default-purge-interval-seconds 60)

(defn- delete-dir!
  [^File dir]
  (when (.exists dir)
    (doseq [f (reverse (file-seq dir))]
      (io/delete-file f true))))

(defn- expired?
  [now stage]
  (.isAfter ^Instant now ^Instant (:expires-at stage)))

(defn- stage-dir
  [root token]
  (io/file root token))

(defn- attach-files
  [root stage]
  (update stage :files
          (fn [files]
            (into {}
                  (map (fn [[k file]]
                         [k (assoc file :tempfile (io/file root (:token stage) (name k)))]))
                  files))))

(defn- create-token
  [token-fn]
  (if token-fn
    (token-fn)
    (let [bytes (byte-array 32)
          rng (SecureRandom.)]
      (.nextBytes rng bytes)
      (.encodeToString (.withoutPadding (Base64/getUrlEncoder)) bytes))))

(defn- purge-expired*!
  [root stages clock]
  (let [now (clock)
        [old _] (swap-vals! stages
                            (fn [m]
                              (into {}
                                    (remove (fn [[_ stage]] (expired? now stage)))
                                    m)))
        expired (keep (fn [[_ stage]] (when (expired? now stage) stage)) old)]
    (doseq [{:keys [token]} expired]
      (delete-dir! (stage-dir root token)))
    (count expired)))

(defrecord MemoryStagedImportStore
  [root stages clock expiry-seconds token-fn executor]
  store/StagedImportStore
  (create-stage! [_ user-id stage]
    (purge-expired*! root stages clock)
    (let [token (create-token token-fn)
          now (clock)
          expires-at (.plusSeconds ^Instant now expiry-seconds)
          files (:files stage)
          dir (stage-dir root token)]
      (.mkdirs dir)
      (doseq [[k {:keys [bytes]}] files]
        (when bytes
          (io/copy ^bytes bytes (io/file dir (name k)))))
      (let [stored (assoc stage
                          :token token
                          :user-id user-id
                          :created-at now
                          :expires-at expires-at
                          :files (update-vals files #(dissoc % :bytes)))]
        (swap! stages assoc token stored)
        (attach-files root stored))))
  (find-stage [_ token user-id]
    (let [stage (get @stages token)]
      (when (and stage (= user-id (:user-id stage)))
        (if (expired? (clock) stage)
          (do (swap! stages (fn [m]
                              (if (identical? stage (get m token))
                                (dissoc m token)
                                m)))
              (delete-dir! (stage-dir root token))
              nil)
          (attach-files root stage)))))
  (claim-stage! [_ token user-id]
    (let [now (clock)
          [old _] (swap-vals!
                   stages
                   (fn [m]
                     (if-let [stage (get m token)]
                       (if (and (= user-id (:user-id stage))
                                (not (expired? now stage)))
                         (dissoc m token)
                         m)
                       m)))
          stage (get old token)]
      (cond
        (not stage) nil
        (not= user-id (:user-id stage)) nil
        (expired? now stage) (do (swap! stages dissoc token)
                                 (delete-dir! (stage-dir root token))
                                 nil)
        :else (attach-files root stage))))
  (restore-stage! [_ stage]
    (if (expired? (clock) stage)
      (do (delete-dir! (stage-dir root (:token stage))) nil)
      (do (swap! stages update (:token stage) #(or % stage))
          (attach-files root stage))))
  (discard-stage! [_ token user-id]
    (let [[old _] (swap-vals!
                   stages
                   (fn [m]
                     (if-let [stage (get m token)]
                       (if (= user-id (:user-id stage))
                         (dissoc m token)
                         m)
                       m)))
          stage (get old token)]
      (when (and stage (= user-id (:user-id stage)))
        (delete-dir! (stage-dir root token))
        stage)))
  (delete-stage-files! [_ stage]
    (delete-dir! (stage-dir root (:token stage)))
    nil)
  (purge-expired! [_]
    (purge-expired*! root stages clock))
  (close! [_]
    (when-let [^java.util.concurrent.ScheduledExecutorService service @executor]
      (.shutdownNow service))
    (reset! stages {})
    (delete-dir! (io/file root))
    nil))

(defn new-memory-staged-import-store
  [{:keys [root clock token-fn expiry-seconds purge-interval-seconds periodic?]
    :or {clock #(Instant/now)
         expiry-seconds default-expiry-seconds
         purge-interval-seconds default-purge-interval-seconds
         periodic? true}}]
  (let [root (or root (str (Files/createTempDirectory
                            "galt-staged-imports"
                            (make-array java.nio.file.attribute.FileAttribute 0))))
        _ (.mkdirs (io/file root))
        executor (when periodic?
                   (Executors/newSingleThreadScheduledExecutor
                    (reify ThreadFactory
                      (newThread [_ r]
                        (doto (Thread. ^Runnable r)
                          (.setDaemon true)
                          (.setName "galt-staged-import-purge"))))))
        record (->MemoryStagedImportStore
                root
                (atom {})
                clock
                expiry-seconds
                token-fn
                (atom executor))]
    (when executor
      (.scheduleWithFixedDelay
       ^java.util.concurrent.ScheduledExecutorService executor
       (fn [] (try (purge-expired*! root (:stages record) (:clock record))
                   (catch Exception _ nil)))
       purge-interval-seconds
       purge-interval-seconds
       TimeUnit/SECONDS))
    record))
