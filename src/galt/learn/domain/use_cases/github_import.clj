(ns galt.learn.domain.use-cases.github-import
  (:require [clojure.string :as str]
            [galt.core.domain.use-cases.upload-asset :as upload-asset]
            [galt.learn.domain.github-client :as github-client]
            [galt.learn.domain.use-cases.import-package :as package-import]))

(def accepted-form "https://github.com/<owner>/<repo>/tree/<ref>/<path>")

(defn- invalid-url
  [reason]
  [:error nil [(str reason " Use " accepted-form ".")]])

(defn- parse-tree-url
  [url]
  (let [rest-path (subs url (count "https://github.com/"))
        rest-path (if (str/ends-with? rest-path "/")
                    (subs rest-path 0 (dec (count rest-path)))
                    rest-path)
        [owner repo section & tail] (str/split rest-path #"/")]
    (cond
      (or (str/blank? owner) (str/blank? repo))
      (invalid-url "GitHub repository roots are not Learn packages.")

      (= section "blob")
      (invalid-url "GitHub blob links point to a file, not a package folder.")

      (not= section "tree")
      (invalid-url "Repository roots and file pages are not Learn packages.")

      (or (< (count tail) 2)
          (some str/blank? tail)
          (some #(#{"." ".."} %) tail)
          (str/includes? rest-path "?")
          (str/includes? rest-path "#"))
      (if (or (empty? tail)
              (and (= 1 (count tail)) (not (str/blank? (first tail)))))
        (invalid-url "GitHub repository roots are not Learn packages.")
        (invalid-url "The GitHub folder URL is not in the accepted shape."))

      :else
      [:ok {:owner owner
            :repo repo
            :remainder (str/join "/" tail)}
       nil])))

(defn parse-url
  [raw]
  (let [url (str/trim (str raw))]
    (cond
      (str/blank? url)
      (invalid-url "Enter a public GitHub folder URL.")

      (not (str/starts-with? url "https://github.com/"))
      (if (str/starts-with? url "http://")
        (invalid-url "Only https:// GitHub folder URLs are accepted.")
        (invalid-url "Only public GitHub folder URLs on https://github.com are accepted."))

      :else
      (parse-tree-url url))))

(defn- github-failure
  [owner repo error]
  (case error
    :rate-limited
    (str "GitHub rate limit reached while reading " owner "/" repo
         ". Wait a few minutes and try again, or upload the folder instead.")

    :network
    (str "Could not reach GitHub to read " owner "/" repo
         ". Check the connection and try again, or upload the folder instead.")

    :not-found
    (str "GitHub repository or ref for " owner "/" repo
         " was not found or is not public. Check the URL and that the repository is public.")

    (str "GitHub could not read " owner "/" repo
         " right now. Try again, or upload the folder instead.")))

(defn- resolve-tree
  [client owner repo remainder]
  (let [segments (str/split remainder #"/")
        candidates (for [i (range (dec (count segments)) 0 -1)]
                     [(str/join "/" (take i segments))
                      (str/join "/" (drop i segments))])]
    (loop [[[ref path] & more] candidates
           last-error :not-found]
      (if-not ref
        {:error last-error}
        (let [resolved (github-client/resolve-ref client owner repo ref)]
          (cond
            (:sha resolved)
            {:ref ref
             :sha (:sha resolved)
             :path path
             :name (last (str/split path #"/"))}

            (= :not-found (:error resolved))
            (recur more :not-found)

            :else
            {:error (:error resolved)}))))))

(defn- per-file-limit
  [upload-config path]
  (let [ext (some-> path (str/split #"\.") last str/lower-case)]
    (when-let [content-type (get upload-asset/extension->content-type ext)]
      (let [category (upload-asset/category-of content-type)]
        {:kind category
         :limit (get upload-config (upload-asset/max-bytes-key category))}))))

(defn- too-large-message
  [kind path upload-config]
  (if (= kind :package)
    "The GitHub folder is larger than 150 MB. Remove or shrink large files and try again."
    (let [limit-mb (quot (get upload-config (upload-asset/max-bytes-key kind)) 1048576)]
      (str "Referenced " (name kind) " \"" path "\" is too large. Use "
           (if (= kind :image) "an image" "a video") " under " limit-mb " MB."))))

(defn- read-referenced-files
  [{:keys [client owner repo sha folder config]} files]
  (let [refs (->> (package-import/referenced-paths files)
                  (remove #{"README.md"})
                  distinct)
        total-files (inc (count refs))]
    (if (> total-files package-import/max-package-files)
      [:error nil [(str "The GitHub folder has more than " package-import/max-package-files
                        " files including README.md; keep at most " package-import/max-package-files
                        ". Remove extra files and try again.")]]
      (let [{:keys [files total errors]}
            (reduce
             (fn [{:keys [files total errors] :as acc} path]
               (if errors
                 acc
                 (let [remaining (- package-import/max-package-bytes total)
                       {:keys [kind limit]} (per-file-limit config path)
                       package-capped? (or (nil? limit) (<= remaining limit))
                       over-kind (if package-capped? :package kind)
                       max-bytes (min remaining (or limit remaining))]
                   (if (<= max-bytes 0)
                     (assoc acc :errors [(too-large-message :package path config)])
                     (let [remote-path (str folder "/" path)
                           result (github-client/fetch-file
                                   client
                                   {:owner owner :repo repo :sha sha :path remote-path
                                    :max-bytes max-bytes})]
                       (cond
                         (:bytes result)
                         (let [bytes (:bytes result)
                               size (alength ^bytes bytes)]
                           (-> acc
                               (assoc-in [:files path]
                                         {:bytes bytes
                                          :size size
                                          :content-type (:content-type result)})
                               (update :total + size)))

                         (= :not-found (:error result))
                         acc

                         (= :too-large (:error result))
                         (assoc acc :errors
                                [(too-large-message over-kind path config)])

                         :else
                         (assoc acc :errors
                                [(github-failure owner repo (:error result))])))))))
             {:files files
              :total (reduce + 0 (map #(or (:size %) 0) (vals files)))
              :errors nil}
             refs)]
        (if errors
          [:error nil errors]
          [:ok {:name (last (str/split folder #"/"))
                :files files}
           nil])))))

(defn fetch-package
  [client raw-url upload-config]
  (let [config (merge upload-asset/default-upload-config upload-config)
        [status parsed errors] (parse-url raw-url)]
    (if (= :error status)
      [:error nil errors]
      (let [{:keys [owner repo remainder]} parsed
            resolved (resolve-tree client owner repo remainder)]
        (if (:error resolved)
          [:error nil [(github-failure owner repo (:error resolved))]]
          (let [{:keys [ref sha path]} resolved
                folder path
                readme-result (github-client/fetch-file
                               client
                               {:owner owner :repo repo :sha sha
                                :path (str folder "/README.md")
                                :max-bytes package-import/max-package-bytes})]
            (cond
              (:bytes readme-result)
              (let [bytes (:bytes readme-result)
                    files {"README.md" {:bytes bytes
                                        :size (alength ^bytes bytes)
                                        :content-type (or (:content-type readme-result) "text/markdown")}}]
                (read-referenced-files
                 {:client client :owner owner :repo repo :sha sha
                  :folder folder :config config}
                 files))

              (= :too-large (:error readme-result))
              [:error nil ["The GitHub folder is larger than 150 MB. Remove or shrink large files and try again."]]

              (= :not-found (:error readme-result))
              [:error nil [(str "GitHub folder \"" folder "\" was not found in " owner "/" repo
                                " at " ref ", or it has no README.md. Check the URL path and try again.")]]

              :else
              [:error nil [(github-failure owner repo (:error readme-result))]])))))))
