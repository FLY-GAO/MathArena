CREATE TABLE account (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    login_key VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL UNIQUE,
    password_hash VARCHAR(100) NOT NULL,
    nickname VARCHAR(40) NOT NULL,
    role ENUM('STUDENT','ADMIN') NOT NULL DEFAULT 'STUDENT',
    status ENUM('ACTIVE','DISABLED') NOT NULL DEFAULT 'ACTIVE',
    auth_epoch BIGINT NOT NULL DEFAULT 0,
    last_checkin_day DATE,
    streak INT NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE exam_type (
    code VARCHAR(16) PRIMARY KEY,
    title VARCHAR(16) NOT NULL UNIQUE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
INSERT INTO exam_type VALUES ('MATH_1','数学一'),('MATH_2','数学二'),('MATH_3','数学三');

CREATE TABLE study_goal (
    user_id BIGINT PRIMARY KEY,
    exam VARCHAR(16) NOT NULL,
    target_score INT NOT NULL CHECK (target_score BETWEEN 0 AND 150),
    daily_count INT NOT NULL CHECK (daily_count BETWEEN 1 AND 200),
    exam_day DATE NOT NULL,
    revision BIGINT NOT NULL DEFAULT 0,
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    FOREIGN KEY (user_id) REFERENCES account(id),
    FOREIGN KEY (exam) REFERENCES exam_type(code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE login_session (
    id CHAR(36) CHARACTER SET ascii PRIMARY KEY,
    user_id BIGINT NOT NULL,
    refresh_digest BINARY(32) NOT NULL UNIQUE,
    rotation BIGINT NOT NULL DEFAULT 0,
    expires_at DATETIME(3) NOT NULL,
    revoked_at DATETIME(3),
    auth_epoch BIGINT NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    INDEX (user_id,revoked_at),
    INDEX (expires_at),
    FOREIGN KEY (user_id) REFERENCES account(id)
) ENGINE=InnoDB;

CREATE TABLE checkin (
    user_id BIGINT NOT NULL,
    study_day DATE NOT NULL,
    streak_after INT NOT NULL,
    PRIMARY KEY(user_id, study_day),
    INDEX(study_day,user_id),
    FOREIGN KEY (user_id) REFERENCES account(id)
) ENGINE=InnoDB;

CREATE TABLE audit_log (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    actor_id BIGINT NOT NULL,
    action VARCHAR(48) NOT NULL,
    target_type VARCHAR(32) NOT NULL,
    target_id VARCHAR(64) NOT NULL,
    trace_id VARCHAR(64) NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    INDEX(actor_id, created_at),
    FOREIGN KEY (actor_id) REFERENCES account(id)
) ENGINE=InnoDB;
