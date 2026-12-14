ALTER TABLE im_practice_record
ADD COLUMN time_cost_ms BIGINT NOT NULL DEFAULT 0 COMMENT '作答耗时（毫秒）' AFTER is_correct;
