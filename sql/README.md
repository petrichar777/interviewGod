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
| 2026-12-13 | ~~create_knowledge_point_and_learning_tables~~ **文件已损坏（内容为 AxiosHeaders JS），禁止执行；改用 2026-12-16 兼容补缺迁移** | [回滚](2026-12-13_create_knowledge_point_and_learning_tables_rollback.sql) |
| 2026-12-13 | [add_result_snapshot_to_im_practice_record](2026-12-13_add_result_snapshot_to_im_practice_record.sql) | [回滚](2026-12-13_add_result_snapshot_to_im_practice_record_rollback.sql) |
| 2026-12-13 | [repair_attempt_and_tags](2026-12-13_repair_attempt_and_tags.sql)（答题提交/回放依赖：按 information_schema 按需补 `im_practice_record` 的 `analysis_snapshot`/`tags_snapshot`/`mode_snapshot` 三列并修复旧标签尾部；须在 attempt_id、result_snapshot、2026-12-16 兼容建表之后单独执行；重复执行幂等；见[迁移与部署验证说明](../docs/技术文档/面试达人-UIX02-DEP-01-答题快照字段迁移与部署验证说明.md)） | 无独立文件（默认保留三列，回退说明见迁移文档） |
| 2026-12-16 | [create_knowledge_point_and_learning_tables_compat](2026-12-16_create_knowledge_point_and_learning_tables_compat.sql)（替代损坏的 2026-12-13 正向脚本；建表补列补索引 + 旧 tags 幂等回填） | [回滚](2026-12-13_create_knowledge_point_and_learning_tables_rollback.sql)（默认保留表与数据） |
| 2026-12-16 | [resume_quota_compensation_fact](2026-12-16_resume_quota_compensation_fact.sql)（BE-03 额度补偿持久化事实表，待执行） | [回滚](2026-12-16_resume_quota_compensation_fact_rollback.sql) |
| 2026-12-16 | [resume_daily_quota_ledger](2026-12-16_resume_daily_quota_ledger.sql)（R03 每日额度持久化占用账本；需在 resume_quota_compensation_fact 之后执行） | [回滚](2026-12-16_resume_daily_quota_ledger_rollback.sql)（默认保留表与数据，需显式 @allow_drop=1） |
| 2026-12-16 | [resume_quota_operation](2026-12-16_resume_quota_operation.sql)（Q04 同步简历优化额度占用/补偿事实；需在 ledger 之后执行） | [回滚](2026-12-16_resume_quota_operation_rollback.sql)（默认保留表与数据，需显式 @allow_drop=1） |
| 2026-12-23 | [ai_model_management_hardening](2026-12-23_ai_model_management_hardening.sql)（M07-AI-01 审查返修：`im_ai_model.metadata_evidence` 预算依据列；须在 2026-12-21 建表后执行，可重复执行） | [回滚](2026-12-23_ai_model_management_hardening_rollback.sql)（默认保留列与数据） |
| 未标日期 | [commission_settings](commission_settings.sql) | 无独立文件 |
| 未标日期 | [im_question_module](im_question_module.sql) | 无独立文件 |
