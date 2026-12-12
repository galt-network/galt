CREATE TABLE user_connections (
  requester_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  addressee_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  status TEXT NOT NULL CHECK (status IN ('pending', 'accepted')),
  created_at TIMESTAMP NOT NULL DEFAULT current_timestamp,
  updated_at TIMESTAMP NOT NULL DEFAULT current_timestamp,
  CONSTRAINT user_connections_no_self CHECK (requester_id <> addressee_id)
);

--;;

CREATE UNIQUE INDEX user_connections_pair_key
  ON user_connections (LEAST(requester_id, addressee_id),
                       GREATEST(requester_id, addressee_id));

--;;

CREATE INDEX user_connections_incoming_idx
  ON user_connections (addressee_id, status, created_at);

--;;

CREATE INDEX user_connections_requester_idx
  ON user_connections (requester_id, status, created_at);
