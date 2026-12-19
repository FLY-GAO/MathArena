-- 只导出计数。每个测试账号仅打一场排位，每位成员四个有效答案和一次交卷。
SELECT COUNT(*) members,
 (SELECT COUNT(*) FROM command_receipt WHERE JSON_CONTAINS_PATH(response_json,'one','$.submissionId')) answer_receipts,
 (SELECT COUNT(*) FROM command_receipt WHERE JSON_CONTAINS_PATH(response_json,'one','$.finishedAt')) finish_receipts,
 SUM((SELECT COUNT(*) FROM duel_answer a WHERE a.room_id=m.room_id AND a.user_id=m.user_id)<>4) bad_answers,
 SUM((SELECT COUNT(*) FROM learning_fact f WHERE f.attempt_id=m.room_id AND f.user_id=m.user_id)<>5) bad_facts,
 SUM((SELECT COUNT(*) FROM outbox_event o WHERE o.attempt_id=m.room_id AND o.event_type='DUEL_FINISHED' AND o.state='DONE')<>1) bad_event,
 SUM((SELECT COUNT(*) FROM command_receipt c WHERE c.actor_id=m.user_id AND JSON_CONTAINS_PATH(response_json,'one','$.finishedAt'))<>1) bad_finish,
 SUM((SELECT COUNT(*) FROM command_receipt c WHERE c.actor_id=m.user_id AND JSON_CONTAINS_PATH(response_json,'one','$.submissionId'))<>4) bad_receipts
FROM duel_member m;
