(ns galt.connect.domain.map-points-repository)

(defprotocol MapPointsRepository
  (user-locations [this]
    "One row per User with a location. Each row carries the city centroid or,
    when only a country is known, the country centroid. Never a User's own
    coordinates or name.")
  (events-around [this window]
    "Located, non-hidden Events whose span overlaps the window {:from :to}.
    `window` is the widest window the use case may need."))
