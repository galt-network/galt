CREATE TABLE group_join_requests (
  group_id UUID NOT NULL REFERENCES groups(id) ON DELETE CASCADE,
  user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  created_at TIMESTAMP NOT NULL DEFAULT current_timestamp,
  PRIMARY KEY (group_id, user_id)
);
--;;
CREATE INDEX group_join_requests_group_idx
  ON group_join_requests (group_id, created_at);
