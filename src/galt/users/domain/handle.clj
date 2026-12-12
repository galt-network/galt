(ns galt.users.domain.handle
  "Generates a User's first Handle from the generated profile name."
  (:require
   [clojure.string :as str]
   [galt.users.domain.profile :as profile]))

(def max-length profile/handle-max-length)

(defn derive-handle
  "The initial Handle for a generated two-word name: spaces and hyphens removed,
  capitalisation kept, at most 16 characters."
  [name]
  (let [stripped (str/replace (str name) #"[ -]" "")]
    (subs stripped 0 (min max-length (count stripped)))))

(defn handle-with-suffix
  "The Handle with numeric suffix `n`: the base itself for 1, otherwise the base
  trimmed so the suffix keeps the Handle within 16 characters."
  [base n]
  (if (<= n 1)
    (subs base 0 (min max-length (count base)))
    (let [suffix (str n)
          room (max 0 (- max-length (count suffix)))
          prefix (subs base 0 (min (count base) room))]
      (str prefix suffix))))

(defn candidates
  "Every Handle a collision may use, in order: base, base2, base3, ..."
  [base]
  (cons (handle-with-suffix base 1)
        (map (partial handle-with-suffix base) (iterate inc 2))))

(defn unique-handle
  "The first candidate for which `taken?` is false. `taken?` must compare
  case-insensitively when the repository holds Handles with other capitalisation."
  [base taken?]
  (first (drop-while taken? (candidates base))))
