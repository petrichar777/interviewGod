ALTER TABLE im_interview_session ADD COLUMN evaluation LONGTEXT NULL COMMENT 'AI评分JSON' AFTER status;
