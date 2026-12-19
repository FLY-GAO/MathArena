-- 按新建隔离库累积对账。每名排位学生只打一局，答对四题、漏一题，应为平局。
SELECT COUNT(*) accounts,(SELECT COUNT(*) FROM checkin) checkins,
 (SELECT COUNT(*) FROM login_session) sessions,
 (SELECT COUNT(*) FROM attempt) papers,
 (SELECT COUNT(*) FROM attempt WHERE closed_at IS NULL OR
 (SELECT COUNT(DISTINCT version_id) FROM attempt_item WHERE attempt_id=attempt.id)<>5) bad_papers
FROM account;
SELECT COUNT(*) tickets,SUM(state='MATCHED') matched,SUM(state='CANCELLED') cancelled,
 SUM(state='EXPIRED') expired,COUNT(DISTINCT room_id) rooms,
 (SELECT COUNT(*) FROM duel_room WHERE starts_at IS NOT NULL) started,
 (SELECT COUNT(*) FROM duel_room WHERE state='FINISHED') finished,
 (SELECT COUNT(*) FROM duel_seat) seats FROM match_ticket;
SELECT COUNT(*) players,(SELECT COUNT(*) FROM duel_answer) answers,
 (SELECT COUNT(*) FROM duel_answer WHERE NOT correct) wrong,
 SUM(NOT ready OR finished_at IS NULL OR correct_count<>4 OR outcome<>'DRAW' OR elapsed_ms<>600000) bad_results,
 (SELECT COUNT(*) FROM rating_ledger) ratings,
 (SELECT COUNT(*) FROM rating_ledger WHERE delta<>0 OR before_score<>1200) bad_ledger,
 (SELECT COUNT(*) FROM duel_rating WHERE pending_attempt_id IS NOT NULL OR elo<>1200) bad_ratings
FROM duel_member;
SELECT COUNT(*) events,SUM(state='DONE') done,SUM(sends) sends,SUM(failures) failures,
 (SELECT COUNT(*) FROM consumed_event) consumed,(SELECT COUNT(*) FROM failed_delivery) dead,
 (SELECT COUNT(*) FROM review_item) reviews,(SELECT COUNT(*) FROM review_item WHERE wrong_count<>1 OR last_verdict<>'MISSED') bad_reviews
 FROM outbox_event;
SELECT COUNT(*) facts,SUM(verdict='CORRECT') correct,SUM(verdict='MISSED') missed,
 SUM(study_day<>DATE(occurred_at+INTERVAL 8 HOUR)) bad_days,
 SUM((slot<=4 AND verdict<>'CORRECT') OR (slot=5 AND verdict<>'MISSED')) bad_facts
 FROM learning_fact;
