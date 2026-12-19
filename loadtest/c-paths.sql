-- 8 人功能分支检查。两场 5:4 胜负，另两场 4:4 到时平局。
SELECT COUNT(*) members,
 SUM(m.outcome='WIN') winners,SUM(m.outcome='LOSS') losers,SUM(m.outcome='DRAW') draws,
 SUM(m.finished_at IS NULL OR r.state<>'FINISHED' OR r.duration_sec<>10 OR
     CASE m.outcome
        WHEN 'WIN' THEN m.correct_count<>5 OR m.elapsed_ms>=10000 OR l.delta<>16
        WHEN 'LOSS' THEN m.correct_count<>4 OR m.elapsed_ms<>10000 OR l.delta<>-16
        WHEN 'DRAW' THEN m.correct_count<>4 OR m.elapsed_ms<>10000 OR l.delta<>0 OR
            m.finished_at<>r.due_at OR r.closed_at<>r.due_at
        ELSE TRUE END) bad_scores,
 SUM(l.delta IS NULL OR d.pending_attempt_id IS NOT NULL OR d.elo<>1200+l.delta) bad_ledger,
 SUM((SELECT COUNT(*) FROM learning_fact f WHERE f.user_id=m.user_id AND f.attempt_id=r.id)<>5) bad_facts
FROM duel_member m JOIN duel_room r ON r.id=m.room_id
LEFT JOIN rating_ledger l USING(room_id,user_id)
LEFT JOIN duel_rating d ON d.user_id=m.user_id AND d.exam=r.exam;
SELECT COUNT(*) events,SUM(state='DONE') done,SUM(failures) failures,
 (SELECT COUNT(*) FROM consumed_event) consumed,
 (SELECT COUNT(*) FROM duel_seat) seats,
 (SELECT COUNT(*) FROM duel_answer WHERE correct AND accepted_at<(SELECT due_at FROM duel_room WHERE id=room_id)) valid,
 (SELECT COUNT(*) FROM duel_answer) answers,
 (SELECT COUNT(*) FROM learning_fact WHERE verdict='MISSED') missed,
 (SELECT COUNT(*) FROM review_item WHERE last_verdict='MISSED' AND wrong_count=1) reviews,
 (SELECT COUNT(*) FROM command_receipt WHERE JSON_CONTAINS_PATH(response_json,'one','$.submissionId')) answer_receipts,
 (SELECT COUNT(*) FROM command_receipt WHERE JSON_CONTAINS_PATH(response_json,'one','$.finishedAt')) finish_receipts
FROM outbox_event;
