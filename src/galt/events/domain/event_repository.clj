(ns galt.events.domain.event-repository)

(defprotocol EventRepository
  (add-event [this event])
  (get-event [this event-id])
  (update-event [this event-id attrs])
  (delete-event [this event-id])
  (save-rsvp [this rsvp])
  (cancel-rsvp [this event-id user-id])
  (find-rsvp [this event-id user-id])
  (count-going [this event-id])
  (list-events [this params]))
