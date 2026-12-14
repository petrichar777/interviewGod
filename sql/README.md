# SQL 文件索引

[返回项目](../README.md) · [技术文档](../docs/README.md)

此表按文件名配对，仅用于查找。执行前核对目标库结构、版本发布说明和备份。缺少同名回滚文件时检查脚本内说明。不要批量执行整个目录。

| 日期 | 变更脚本 | 配套回滚 |
| --- | --- | --- |
| 2026-03-23 | [add_time_cost_ms_to_im_practice_record](2026-03-23_add_time_cost_ms_to_im_practice_record.sql) | 无独立文件 |
| 2026-05-24 | [add_evaluation_to_im_interview_session](2026-05-24_add_evaluation_to_im_interview_session.sql) | 无独立文件 |
| 2026-06-02 | [create_im_resume_optimization](2026-06-02_create_im_resume_optimization.sql) | 无独立文件 |
| 2026-06-06 | [add_draft_status_to_im_question](2026-06-06_add_draft_status_to_im_question.sql) | 无独立文件 |
| 2026-12-01 | [add_context_fields_to_im_interview_session](2026-12-01_add_context_fields_to_im_interview_session.sql) | [回滚](2026-12-01_add_context_fields_to_im_interview_session_rollback.sql) |
| 2026-12-01 | [add_coverage_plan_to_im_interview_session](2026-12-01_add_coverage_plan_to_im_interview_session.sql) | [回滚](2026-12-01_add_coverage_plan_to_im_interview_session_rollback.sql) |
| 2026-12-01 | [add_version_fields_to_im_resume_optimization](2026-12-01_add_version_fields_to_im_resume_optimization.sql) | [回滚](2026-12-01_add_version_fields_to_im_resume_optimization_rollback.sql) |
| 2026-12-01 | [create_im_analytics_event](2026-12-01_create_im_analytics_event.sql) | [回滚](2026-12-01_create_im_analytics_event_rollback.sql) |
| 2026-12-05 | [add_experience_upgrade_fields](2026-12-05_add_experience_upgrade_fields.sql) | [回滚](2026-12-05_add_experience_upgrade_fields_rollback.sql) |
| 2026-12-06 | [add_review_content_to_im_interview_message](2026-12-06_add_review_content_to_im_interview_message.sql) | [回滚](2026-12-06_add_review_content_to_im_interview_message_rollback.sql) |
| 2026-12-06 | [add_scene_fields_to_im_interview_session](2026-12-06_add_scene_fields_to_im_interview_session.sql) | [回滚](2026-12-06_add_scene_fields_to_im_interview_session_rollback.sql) |
| 2026-12-07 | [add_kind_to_im_interview_message](2026-12-07_add_kind_to_im_interview_message.sql) | [回滚](2026-12-07_add_kind_to_im_interview_message_rollback.sql) |
| 2026-12-11 | [add_runtime_state](2026-12-11_add_runtime_state.sql) | [回滚](2026-12-11_add_runtime_state_rollback.sql) |
| 2026-12-12 | [add_runtime_state_and_column_comments](2026-12-12_add_runtime_state_and_column_comments.sql) | [回滚](2026-12-12_add_runtime_state_and_column_comments_rollback.sql) |
| 2026-12-13 | [add_attempt_id_to_im_practice_record](2026-12-13_add_attempt_id_to_im_practice_record.sql) | [回滚](2026-12-13_add_attempt_id_to_im_practice_record_rollback.sql) |
| 2026-12-13 | [create_knowledge_point_and_learning_tables](2026-12-13_create_knowledge_point_and_learning_tables.sql) | [回滚](2026-12-13_create_knowledge_point_and_learning_tables_rollback.sql) |
| 2026-12-13 | [add_result_snapshot_to_im_practice_record](2026-12-13_add_result_snapshot_to_im_practice_record.sql) | [回滚](2026-12-13_add_result_snapshot_to_im_practice_record_rollback.sql) |
| 2026-12-13 | [add_result_snapshot_to_im_practice_record](2026-12-13_add_result_snapshot_to_im_practice_record.sql) | [回滚](2026-12-13_add_result_snapshot_to_im_practice_record_rollback.sql) |
| 未标日期 | [commission_settings](commission_settings.sql) | 无独立文件 |
| 未标日期 | [im_question_module](im_question_module.sql) | 无独立文件 |
