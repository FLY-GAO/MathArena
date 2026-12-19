CREATE TABLE knowledge_point (
 id BIGINT AUTO_INCREMENT PRIMARY KEY,
 parent_id BIGINT NULL,
 subject VARCHAR(32) NOT NULL,
 code VARCHAR(48) NOT NULL UNIQUE,
 title VARCHAR(80) NOT NULL,
 enabled BOOLEAN NOT NULL DEFAULT TRUE,
 FOREIGN KEY(parent_id) REFERENCES knowledge_point(id),
 INDEX(subject,parent_id)
);

CREATE TABLE question (
 id BIGINT AUTO_INCREMENT PRIMARY KEY,
 stable_code VARCHAR(64) COLLATE utf8mb4_bin NOT NULL UNIQUE,
 current_version_id BIGINT NULL,
 revision BIGINT NOT NULL DEFAULT 0,
 INDEX(current_version_id)
) DEFAULT CHARSET=utf8mb4;

CREATE TABLE question_version (
 id BIGINT AUTO_INCREMENT PRIMARY KEY,
 question_id BIGINT NOT NULL,
 version_no INT NOT NULL,
 status ENUM('DRAFT','PUBLISHED','ARCHIVED','REJECTED') NOT NULL,
 kind ENUM('SINGLE','NUMERIC','SUBJECTIVE') NOT NULL,
 difficulty TINYINT NOT NULL CHECK(difficulty BETWEEN 1 AND 5),
 stem TEXT NOT NULL,
 options_json JSON NOT NULL,
 primary_point_id BIGINT NOT NULL,
 syllabus_year INT NOT NULL,
 source_note VARCHAR(255) NOT NULL,
 author_id BIGINT,
 created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 UNIQUE(question_id,version_no),
 FOREIGN KEY(question_id) REFERENCES question(id),
 FOREIGN KEY(primary_point_id) REFERENCES knowledge_point(id),
 FOREIGN KEY(author_id) REFERENCES account(id),
 INDEX(status,syllabus_year,kind,difficulty,id)
);
ALTER TABLE question ADD FOREIGN KEY(current_version_id) REFERENCES question_version(id);

CREATE TABLE version_exam (
 version_id BIGINT NOT NULL,
 exam VARCHAR(16) NOT NULL,
 PRIMARY KEY(version_id,exam),
 FOREIGN KEY(version_id) REFERENCES question_version(id),
 FOREIGN KEY(exam) REFERENCES exam_type(code)
) DEFAULT CHARSET=utf8mb4;
CREATE TABLE solution (
 version_id BIGINT PRIMARY KEY,
 expected TEXT NOT NULL,
 steps_json JSON NOT NULL,
 explanation TEXT NOT NULL,
 FOREIGN KEY(version_id) REFERENCES question_version(id)
);
CREATE TABLE favorite (
 user_id BIGINT NOT NULL,
 question_id BIGINT NOT NULL,
 created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3),
 PRIMARY KEY(user_id,question_id),
 FOREIGN KEY(user_id) REFERENCES account(id),
 FOREIGN KEY(question_id) REFERENCES question(id)
);
CREATE TABLE import_batch (
 id BIGINT AUTO_INCREMENT PRIMARY KEY,
 admin_id BIGINT NOT NULL,
 rows_json JSON NOT NULL,
 state VARCHAR(16) NOT NULL,
 expires_at DATETIME(3) NOT NULL,
 FOREIGN KEY(admin_id) REFERENCES account(id)
);
CREATE TABLE attempt (
 id BIGINT AUTO_INCREMENT PRIMARY KEY,
 user_id BIGINT NOT NULL,
 exam VARCHAR(16) NOT NULL,
 starts_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 deadline_at DATETIME(3) NOT NULL,
 closed_at DATETIME(3),
 revision BIGINT NOT NULL DEFAULT 1,
 active_user BIGINT GENERATED ALWAYS AS (IF(closed_at IS NULL,user_id,NULL)) STORED UNIQUE,
 FOREIGN KEY(user_id) REFERENCES account(id),
 UNIQUE(id,user_id),
 INDEX(user_id,closed_at,id)
);
CREATE TABLE attempt_item (
 attempt_id BIGINT NOT NULL,
 slot INT NOT NULL,
 version_id BIGINT NOT NULL,
 PRIMARY KEY(attempt_id,slot),
 UNIQUE(attempt_id,version_id),
 FOREIGN KEY(attempt_id) REFERENCES attempt(id),
 FOREIGN KEY(version_id) REFERENCES question_version(id)
);
CREATE TABLE submission (
 id BIGINT AUTO_INCREMENT PRIMARY KEY,
 attempt_id BIGINT NOT NULL,
 user_id BIGINT NOT NULL,
 slot INT NOT NULL,
 input_value TEXT NOT NULL,
 verdict VARCHAR(20) NOT NULL,
 accepted_at DATETIME(3) NOT NULL,
 UNIQUE(attempt_id,slot),
 FOREIGN KEY(attempt_id,slot) REFERENCES attempt_item(attempt_id,slot),
 FOREIGN KEY(attempt_id,user_id) REFERENCES attempt(id,user_id)
);
CREATE TABLE command_receipt (
 actor_id BIGINT NOT NULL,
 request_key VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 body_hash BINARY(32) NOT NULL,
 response_json JSON NOT NULL,
 created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3),
 PRIMARY KEY(actor_id,request_key),
 FOREIGN KEY(actor_id) REFERENCES account(id)
);
CREATE TABLE bank_audit (
 id BIGINT AUTO_INCREMENT PRIMARY KEY,
 actor_id BIGINT NOT NULL,
 action VARCHAR(32) NOT NULL,
 target_id BIGINT NOT NULL,
 reason VARCHAR(255) NOT NULL,
 created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3),
 FOREIGN KEY(actor_id) REFERENCES account(id)
);
