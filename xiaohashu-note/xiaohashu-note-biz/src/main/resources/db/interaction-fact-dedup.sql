-- 互动落库与删除计数补偿共用的幂等记录；与事实及 Outbox 同事务写入。
CREATE TABLE IF NOT EXISTS t_note_interaction_fact_seen (
    event_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    note_id BIGINT NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (event_id),
    KEY idx_note_id (note_id)
) ENGINE=InnoDB;
