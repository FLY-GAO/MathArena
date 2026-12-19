-- C2.3 仅在本轮清空后的测试库对账。先按业务键聚合，再逐席位校验，缺失行按零处理。
WITH receipts AS (
  SELECT actor_id,
    SUM(JSON_CONTAINS_PATH(response_json,'one','$.submissionId')) AS submitted,
    SUM(JSON_CONTAINS_PATH(response_json,'one','$.finishedAt')) AS finished
  FROM command_receipt GROUP BY actor_id
), answers AS (
  SELECT room_id,user_id,COUNT(*) AS n FROM duel_answer GROUP BY room_id,user_id
), facts AS (
  SELECT attempt_id,user_id,COUNT(*) AS n FROM learning_fact GROUP BY attempt_id,user_id
), completed AS (
  SELECT attempt_id,COUNT(*) AS n FROM outbox_event
  WHERE event_type='DUEL_FINISHED' AND state='DONE' GROUP BY attempt_id
)
SELECT COUNT(*) members,
  (SELECT SUM(submitted) FROM receipts) answer_receipts,
  (SELECT SUM(finished) FROM receipts) finish_receipts,
  SUM(COALESCE(a.n,0)<>4) bad_answers,
  SUM(COALESCE(f.n,0)<>5) bad_facts,
  SUM(COALESCE(o.n,0)<>1) bad_event,
  SUM(COALESCE(c.finished,0)<>1) bad_finish,
  SUM(COALESCE(c.submitted,0)<>4) bad_receipts
FROM duel_member m
LEFT JOIN answers a ON a.room_id=m.room_id AND a.user_id=m.user_id
LEFT JOIN facts f ON f.attempt_id=m.room_id AND f.user_id=m.user_id
LEFT JOIN completed o ON o.attempt_id=m.room_id
LEFT JOIN receipts c ON c.actor_id=m.user_id;
