(ns galt.events.adapters.rsvp-sql)

(defn going-count-expression
  "The going total over an Event's RSVPs: the sum of 1 plus companions, 0 when
  there is none. Pass the companions column used by the caller's query."
  [companions-column]
  [:coalesce [:sum [:+ [:inline 1] companions-column]] [:inline 0]])
