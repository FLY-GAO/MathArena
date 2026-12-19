CREATE TABLE duel_room (
 id BIGINT PRIMARY KEY AUTO_INCREMENT,
 mode ENUM('RANKED','FRIEND') NOT NULL,
 state ENUM('INVITING','READY','RUNNING','FINISHED','CANCELLED') NOT NULL,
 exam VARCHAR(16) NOT NULL,
 point_id BIGINT,
 item_count INT NOT NULL,
 duration_sec INT NOT NULL,
 revision BIGINT NOT NULL DEFAULT 1,
 invite_hash BINARY(32) UNIQUE,
 pair_key VARCHAR(64) UNIQUE,
 starts_at DATETIME(3),
 due_at DATETIME(3) NOT NULL,
 closed_at DATETIME(3),
 INDEX(state,due_at)
) AUTO_INCREMENT=1000000000000;
CREATE TABLE duel_member (
 room_id BIGINT NOT NULL,
 user_id BIGINT NOT NULL,
 ready BOOLEAN NOT NULL DEFAULT FALSE,
 finished_at DATETIME(3),
 correct_count INT,
 elapsed_ms BIGINT,
 outcome VARCHAR(8),
 PRIMARY KEY(room_id,user_id),
 FOREIGN KEY(room_id) REFERENCES duel_room(id),
 FOREIGN KEY(user_id) REFERENCES account(id),
 INDEX(user_id,room_id)
);
CREATE TABLE duel_item (
 room_id BIGINT NOT NULL,
 slot INT NOT NULL,
 version_id BIGINT NOT NULL,
 PRIMARY KEY(room_id,slot),
 UNIQUE(room_id,version_id),
 FOREIGN KEY(room_id) REFERENCES duel_room(id),
 FOREIGN KEY(version_id) REFERENCES question_version(id)
);
CREATE TABLE duel_answer (
 id BIGINT PRIMARY KEY AUTO_INCREMENT,
 room_id BIGINT NOT NULL,
 user_id BIGINT NOT NULL,
 slot INT NOT NULL,
 input_value VARCHAR(80) NOT NULL,
 correct BOOLEAN NOT NULL,
 accepted_at DATETIME(3) NOT NULL,
 UNIQUE(room_id,user_id,slot),
 FOREIGN KEY(room_id,user_id) REFERENCES duel_member(room_id,user_id),
 FOREIGN KEY(room_id,slot) REFERENCES duel_item(room_id,slot)
);
CREATE TABLE duel_rating (
 user_id BIGINT NOT NULL,
 exam VARCHAR(16) NOT NULL,
 elo INT NOT NULL DEFAULT 1200,
 pending_attempt_id BIGINT,
 PRIMARY KEY(user_id,exam),
 FOREIGN KEY(user_id) REFERENCES account(id),
 FOREIGN KEY(pending_attempt_id) REFERENCES duel_room(id)
);
CREATE TABLE match_ticket (
 id BIGINT PRIMARY KEY AUTO_INCREMENT,
 user_id BIGINT NOT NULL,
 exam VARCHAR(16) NOT NULL,
 point_id BIGINT,
 item_count INT NOT NULL,
 elo INT NOT NULL,
 state ENUM('QUEUED','RESERVING','CANCELLED','MATCHED','EXPIRED','FAILED') NOT NULL,
 queued_at DATETIME(3) NOT NULL,
 expires_at DATETIME(3) NOT NULL,
 lease_id CHAR(36),
 lease_until DATETIME(3),
 room_id BIGINT,
 revision BIGINT NOT NULL DEFAULT 1,
 FOREIGN KEY(user_id) REFERENCES account(id),
 FOREIGN KEY(room_id) REFERENCES duel_room(id),
 INDEX(state,id),INDEX(state,expires_at),INDEX(state,lease_until)
);
CREATE TABLE duel_seat (
 user_id BIGINT PRIMARY KEY,
 ticket_id BIGINT UNIQUE,
 room_id BIGINT,
 CHECK ((ticket_id IS NULL) <> (room_id IS NULL)),
 FOREIGN KEY(user_id) REFERENCES account(id),
 FOREIGN KEY(ticket_id) REFERENCES match_ticket(id),
 FOREIGN KEY(room_id) REFERENCES duel_room(id)
);
CREATE TABLE outbox_event (
 event_id CHAR(36) PRIMARY KEY,
 event_type VARCHAR(48) NOT NULL,
 attempt_id BIGINT NOT NULL,
 state VARCHAR(16) NOT NULL DEFAULT 'PENDING',
 created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 UNIQUE(event_type,attempt_id),
 INDEX(state,created_at)
);
