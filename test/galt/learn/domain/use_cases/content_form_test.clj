(ns galt.learn.domain.use-cases.content-form-test
  (:require [clojure.test :refer [deftest is testing]]
            [galt.learn.domain.curriculum-repository :as cr]
            [galt.learn.domain.module-repository :as mr]
            [galt.learn.domain.use-cases.content-form :as form]))

(defn- params
  [overrides]
  (merge {:title "Sound Architecture" :slug "sound-architecture"
          :summary "Summary" :topics [] :content "Body"}
         overrides))

(defn- base
  [overrides]
  (merge {:title "Sound Architecture" :slug "sound-architecture"
          :summary "Summary" :topics [] :content ""}
         overrides))

(defn- fake-module-repo
  [rows]
  (reify mr/ModuleRepository
    (add-module [_ module lesson-ids]
      (let [saved (assoc module :id (or (:id module) (random-uuid)) :lesson-ids lesson-ids)]
        (swap! rows conj saved)
        saved))
    (find-module-by-id [_ id] (first (filter #(= id (:id %)) @rows)))
    (find-module-by-slug [_ slug] (first (filter #(= slug (:slug %)) @rows)))
    (find-module-title-by-slug [_ slug] (some-> (first (filter #(= slug (:slug %)) @rows)) :title))
    (update-module [_ id attrs lesson-ids]
      (let [updated (merge (first (filter #(= id (:id %)) @rows)) attrs {:lesson-ids lesson-ids})]
        (swap! rows (fn [rs] (map #(if (= id (:id %)) updated %) rs)))
        updated))
    (delete-module [_ id] (swap! rows (fn [rs] (remove #(= id (:id %)) rs))) nil)
    (list-modules [_ _] @rows)
    (count-modules [_] (count @rows))
    (module-titles-by-lesson [_ _] {})))

(defn- fake-curriculum-repo
  [rows]
  (reify cr/CurriculumRepository
    (add-curriculum [_ curriculum module-ids]
      (let [saved (assoc curriculum :id (or (:id curriculum) (random-uuid)) :module-ids module-ids)]
        (swap! rows conj saved)
        saved))
    (find-curriculum-by-id [_ id] (first (filter #(= id (:id %)) @rows)))
    (find-curriculum-by-slug [_ slug] (first (filter #(= slug (:slug %)) @rows)))
    (find-curriculum-title-by-slug [_ slug] (some-> (first (filter #(= slug (:slug %)) @rows)) :title))
    (update-curriculum [_ id attrs module-ids]
      (let [updated (merge (first (filter #(= id (:id %)) @rows)) attrs {:module-ids module-ids})]
        (swap! rows (fn [rs] (map #(if (= id (:id %)) updated %) rs)))
        updated))
    (delete-curriculum [_ id] (swap! rows (fn [rs] (remove #(= id (:id %)) rs))) nil)
    (list-curricula [_ _] @rows)
    (count-curricula [_] (count @rows))))

(deftest parse-form-derives-or-keeps-slug
  (is (= "sound-architecture"
         (:slug (form/parse-form (params {:slug " "})))))
  (is (= "custom-slug"
         (:slug (form/parse-form (params {:slug " custom-slug " :title "Something Else"}))))))

(deftest validate-slug-rules-test
  (testing "a valid module or curriculum has no errors"
    (is (empty? (form/validate (base {}) {}))))
  (testing "accepts a 1 to 80 character lowercase hyphenated slug"
    (is (empty? (form/validate (base {:slug "admins"}) {})))
    (is (empty? (form/validate (base {:slug (apply str (repeat 80 "a"))}) {}))))
  (testing "rejects invalid and reserved slugs with lesson messages"
    (is (= ["Slug is reserved."]
           (form/validate (base {:slug "admin"}) {})))
    (is (= ["Slug must be lowercase words joined by hyphens."]
           (form/validate (base {:slug "Sound-Architecture"}) {})))
    (is (= ["Slug must be lowercase words joined by hyphens."]
           (form/validate (base {:slug "sound_architecture"}) {})))
    (is (= ["Slug must be lowercase words joined by hyphens."]
           (form/validate (base {:slug (apply str (repeat 81 "a"))}) {}))))
  (testing "a slug conflict names the other item"
    (is (= ["That slug is already used by Other Module."]
           (form/validate (base {:slug "shared"})
                          {:slug-taken-by {:title "Other Module"}})))))

(deftest create-module-rejects-invalid-and-duplicate-slugs
  (let [rows (atom [])
        repo (fake-module-repo rows)]
    (is (= :error (first (form/create-module {:module-repo repo}
                                             (params {:slug "Bad Slug"}) nil))))
    (is (empty? @rows))
    (let [[status _ errors] (form/create-module {:module-repo repo}
                                               (params {:title "First" :slug "shared"}) nil)]
      (is (= :ok status) (pr-str errors))
      (is (= "shared" (:slug (first @rows)))))
    (let [[status _ errors] (form/create-module {:module-repo repo}
                                               (params {:title "Second" :slug "shared"}) nil)]
      (is (= :error status))
      (is (some #(clojure.string/includes? % "First") errors))
      (is (= 1 (count @rows))))))

(deftest ordered-ids-preserves-hidden-order-field
  (let [a #uuid "00000000-0000-0000-0000-00000000000a"
        b #uuid "00000000-0000-0000-0000-00000000000b"
        c #uuid "00000000-0000-0000-0000-00000000000c"]
    (is (= [b a]
           (form/ordered-ids {:lesson-ids [(str a) (str b)]
                              :lesson-order (str b "," a)}
                             :lesson-ids :lesson-order)))
    (is (= [b a]
           (form/ordered-ids {:lesson-ids [(str a) (str b)]
                              :lesson-order [(str b) (str a)]}
                             :lesson-ids :lesson-order)))
    (is (= [a]
           (form/ordered-ids {:lesson-ids [(str a)]
                              :lesson-order (str b "," c)}
                             :lesson-ids :lesson-order)))))

(deftest update-module-allows-keeping-its-own-slug
  (let [id (random-uuid)
        rows (atom [{:id id :title "Existing" :slug "shared"}])
        repo (fake-module-repo rows)
        [status result errors] (form/update-module {:module-repo repo} id
                                                   (params {:title "Renamed" :slug "shared"}) nil)]
    (is (= :ok status) (pr-str errors))
    (is (= "shared" (:slug result)))
    (is (= "Renamed" (:title (first @rows))))))

(deftest modules-and-curricula-may-share-a-slug
  (let [module-rows (atom [])
        curriculum-rows (atom [])
        module-repo (fake-module-repo module-rows)
        curriculum-repo (fake-curriculum-repo curriculum-rows)]
    (is (= :ok (first (form/create-module {:module-repo module-repo}
                                         (params {:slug "shared"}) nil))))
    (is (= :ok (first (form/create-curriculum {:curriculum-repo curriculum-repo}
                                             (params {:slug "shared"}) nil))))
    (is (= "shared" (:slug (first @module-rows))))
    (is (= "shared" (:slug (first @curriculum-rows))))
    (is (= :error (first (form/create-curriculum {:curriculum-repo curriculum-repo}
                                                (params {:title "Other" :slug "shared"}) nil))))))
