ALTER TABLE outbox_event
 ADD COLUMN next_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 ADD COLUMN lease CHAR(36),
 ADD COLUMN sends INT NOT NULL DEFAULT 0,
 ADD COLUMN failures INT NOT NULL DEFAULT 0,
 ADD COLUMN cause_code VARCHAR(64),
 ADD COLUMN completed_at DATETIME(3),
 ADD INDEX dispatch_idx(state,next_at);
CREATE TABLE consumed_event (
 consumer_name VARCHAR(40) NOT NULL,
 event_id CHAR(36) NOT NULL,
 processed_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 PRIMARY KEY(consumer_name,event_id)
);
CREATE TABLE failed_delivery (
 event_id CHAR(36) PRIMARY KEY,
 cause_code VARCHAR(64) NOT NULL,
 failures INT NOT NULL,
 failed_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 FOREIGN KEY(event_id) REFERENCES outbox_event(event_id)
);
CREATE TABLE replay_audit (
 id BIGINT AUTO_INCREMENT PRIMARY KEY,
 event_id CHAR(36) NOT NULL,
 actor_id BIGINT NOT NULL,
 reason VARCHAR(255) NOT NULL,
 created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
);
CREATE TABLE rating_ledger (
 room_id BIGINT NOT NULL,
 user_id BIGINT NOT NULL,
 exam VARCHAR(16) NOT NULL,
 before_score INT NOT NULL,
 delta INT NOT NULL,
 study_day DATE NOT NULL,
 PRIMARY KEY(room_id,user_id),
 INDEX(exam,study_day,user_id),
 FOREIGN KEY(room_id,user_id) REFERENCES duel_member(room_id,user_id)
);
CREATE TABLE board_revision (
 id INT PRIMARY KEY,
 revision BIGINT NOT NULL
);
INSERT INTO board_revision VALUES(1,1);

CREATE TABLE learning_fact (
 attempt_id BIGINT NOT NULL,
 user_id BIGINT NOT NULL,
 slot INT NOT NULL,
 exam VARCHAR(16) NOT NULL,
 version_id BIGINT NOT NULL,
 question_id BIGINT NOT NULL,
 point_id BIGINT NOT NULL,
 verdict ENUM('CORRECT','WRONG','MISSED','SELF_REVIEW') NOT NULL,
 occurred_at DATETIME(3) NOT NULL,
 study_day DATE NOT NULL,
 elapsed_ms BIGINT,
 PRIMARY KEY(attempt_id,user_id,slot),
 INDEX(user_id,exam,study_day,point_id),
 INDEX(user_id,question_id,occurred_at),
 FOREIGN KEY(version_id) REFERENCES question_version(id)
);
CREATE TABLE mastery_action (
 id BIGINT AUTO_INCREMENT PRIMARY KEY,
 user_id BIGINT NOT NULL,
 question_id BIGINT NOT NULL,
 mastered BOOLEAN NOT NULL,
 acted_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 INDEX(user_id,question_id,acted_at)
);
CREATE TABLE review_item (
 user_id BIGINT NOT NULL,
 question_id BIGINT NOT NULL,
 version_id BIGINT NOT NULL,
 last_attempt_id BIGINT NOT NULL,
 last_verdict VARCHAR(16) NOT NULL,
 wrong_count INT NOT NULL,
 stage INT NOT NULL,
 due_day DATE,
 PRIMARY KEY(user_id,question_id),
 INDEX(user_id,due_day)
);
CREATE TABLE recommendation (
 id BIGINT AUTO_INCREMENT PRIMARY KEY,
 user_id BIGINT NOT NULL,
 version_id BIGINT NOT NULL,
 exam VARCHAR(16) NOT NULL,
 rule_revision VARCHAR(16) NOT NULL,
 reason VARCHAR(80) NOT NULL,
 attempts INT NOT NULL,
 correct INT NOT NULL,
 due_day DATE,
 shown_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 INDEX(user_id,shown_at)
);
ALTER TABLE attempt ADD COLUMN recommendation_id BIGINT,
 ADD FOREIGN KEY(recommendation_id) REFERENCES recommendation(id),
 ADD INDEX overdue(closed_at,deadline_at);
INSERT INTO outbox_event(event_id,event_type,attempt_id)
 SELECT UUID(),'PRACTICE_FINISHED',id FROM attempt WHERE closed_at IS NOT NULL;
