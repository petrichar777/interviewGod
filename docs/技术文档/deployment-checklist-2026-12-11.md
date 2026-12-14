# 本次部署前置检查（2026-12-11）

1. 先执行 `sql/2026-12-11_add_runtime_state.sql`，再发布后端。回滚先撤回程序，再执行同名 `_rollback.sql`。新增字段不改变历史成绩。
2. 为后端进程注入以下环境变量；application.yml不再保留实际访问凭据。

| 原配置路径 | 环境变量 |
|---|---|
| spring.datasource.password | `SPRING_DATASOURCE_PASSWORD` |
| spring.data.redis.password | `SPRING_DATA_REDIS_PASSWORD` |
| spring.mail.password | `SPRING_MAIL_PASSWORD` |
| deepseek.api-key | `DEEPSEEK_API_KEY` |
| zhipu.api-key | `ZHIPU_API_KEY` |

3. 已经存在于历史文件或远端仓库的旧凭据仍需要在对应服务轮换；删除当前文件中的值不等于撤销旧凭据。本次未操作远端账户。
4. 按内测→灰度→全量配置三个功能开关，生产部署时确认环境配置。
5. 用3条历史会话、综合完整一场、算法专项3轮、训练提示/换问、Redis失效恢复分别回归。
6. 用375/768/834/1024宽度与iOS Safari检查导航、上传、输入区及弹窗。真实AI性能P95、成本和答法长度质量需在预发/灰度验证。

三个新能力默认关闭（rollout 0）。内测/全量启用分别设置：

```text
INTERVIEW_COVERAGE_DRIVEN_ENABLED=true
INTERVIEW_COVERAGE_DRIVEN_ROLLOUT_PERCENT=100
INTERVIEW_TRAINING_MODE_ENABLED=true
INTERVIEW_TRAINING_MODE_ROLLOUT_PERCENT=100
INTERVIEW_PRESCRIPTION_REPORT_ENABLED=true
INTERVIEW_PRESCRIPTION_REPORT_ROLLOUT_PERCENT=100
```

灰度时把对应ROLLOUT_PERCENT改成10或30。关闭ENABLED会覆盖存量会话功能快照，立即禁止后续训练动作/答法生成，并使后续问答按固定轮次回退；已经发送给用户的内容不会撤回。
