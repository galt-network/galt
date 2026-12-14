(ns galt.posts.domain.use-cases.update-post)

(defn update-post-use-case
  [{:keys [update-post get-post]}
   {:keys [updater-id post-id post]}]
  (let [existing-post (get-post post-id)]
    (cond
      (not (= (:author-id existing-post) updater-id))
      [:error :posts/err-not-allowed]

      (> 10 (count (:title post)))
      [:error :posts/err-title-length]

      (not (<= 10 (count (:content post)) 10000))
      [:error :posts/err-content-length]

      :else [:ok (update-post post-id post)])))
