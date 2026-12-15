(ns galt.learn.adapters.github-client
  (:require [charred.api :as json]
            [clojure.string :as str]
            [galt.learn.domain.github-client :as github-client]
            [org.httpkit.client :as http])
  (:import (java.io ByteArrayInputStream ByteArrayOutputStream InputStream)
           (java.net URLEncoder)))

(def ^:private api-base "https://api.github.com")
(def ^:private raw-base "https://raw.githubusercontent.com")

(defn- encode
  [s]
  (-> (URLEncoder/encode (str s) "UTF-8")
      (str/replace "+" "%20")))

(defn- encode-path
  [path]
  (str/join "/" (map encode (str/split path #"/"))))

(defn- base-headers
  []
  {"User-Agent" "galt"
   "Accept" "application/vnd.github+json"})

(defn- header-value
  [headers header-name]
  (some (fn [[k v]]
          (when (= header-name (str/lower-case (name k))) v))
        headers))

(defn- close-body!
  [body]
  (when (instance? java.io.Closeable body)
    (.close ^java.io.Closeable body)))

(defn- status-error
  [status headers body-text]
  (cond
    (or (= status 429)
        (and (= status 403)
             (or (nil? body-text)
                 (= "0" (header-value headers "x-ratelimit-remaining"))
                 (str/includes? (str/lower-case (str body-text)) "rate limit"))))
    :rate-limited

    (contains? #{401 403 404 422} status)
    :not-found

    :else
    :server))

(defn- read-limited
  [^InputStream stream max-bytes]
  (let [out (ByteArrayOutputStream.)
        buf (byte-array 8192)]
    (loop [total 0]
      (let [n (.read stream buf)]
        (cond
          (neg? n) {:ok? true :bytes (.toByteArray out)}
          (> (+ total n) max-bytes) {:ok? false}
          :else
          (do (.write out buf 0 n)
              (recur (+ total n))))))))

(defn- read-body
  [body max-bytes]
  (cond
    (and (some? body) (not (instance? InputStream body)))
    (let [bytes (cond
                  (bytes? body) body
                  (string? body) (.getBytes ^String body "UTF-8")
                  :else (byte-array 0))]
      (if (> (alength ^bytes bytes) max-bytes)
        {:ok? false}
        {:ok? true :bytes bytes}))

    :else
    (read-limited (or body (ByteArrayInputStream. (byte-array 0))) max-bytes)))

(defn- resolve-ref*
  [request owner repo ref]
  (let [res (request {:url (str api-base "/repos/" (encode owner) "/" (encode repo)
                               "/commits/" (encode ref))
                      :method :get
                      :as :text
                      :headers (base-headers)})]
    (cond
      (:error res)
      {:error :network}

      (= 200 (:status res))
      (let [parsed (try (json/read-json (:body res)) (catch Exception _ nil))
            sha (or (:sha parsed) (get parsed "sha"))]
        (if (string? sha)
          {:sha sha}
          {:error :server}))

      :else
      {:error (status-error (:status res) (:headers res) (:body res))})))

(defn- fetch-file*
  [request {:keys [owner repo sha path max-bytes]}]
  (let [res (request {:url (str raw-base "/" (encode owner) "/" (encode repo)
                               "/" (encode sha) "/" (encode-path path))
                      :method :get
                      :as :stream
                      :headers (base-headers)})]
    (cond
      (:error res)
      {:error :network}

      (= 200 (:status res))
      (let [body (:body res)
            declared (some-> (header-value (:headers res) "content-length") parse-long)]
        (if (and declared (> declared max-bytes))
          (do (close-body! body) {:error :too-large})
          (let [read (read-body body max-bytes)]
            (close-body! body)
            (if (:ok? read)
              {:bytes (:bytes read)
               :size (alength ^bytes (:bytes read))
               :content-type (header-value (:headers res) "content-type")}
              {:error :too-large}))))

      :else
      (do (close-body! (:body res))
          {:error (status-error (:status res) (:headers res) nil)}))))

(defrecord HttpGitHubClient [request]
  github-client/GitHubClient
  (resolve-ref [_ owner repo ref]
    (resolve-ref* request owner repo ref))
  (fetch-file [_ file-request]
    (fetch-file* request file-request)))

(defn- default-request
  [opts]
  @(http/request opts))

(defn new-github-client
  ([] (new-github-client default-request))
  ([request] (->HttpGitHubClient request)))
