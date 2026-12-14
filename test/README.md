# 测试脚本索引

[项目导航](../README.md) · [报告目录](../docs/测试文档/) · [截图目录](../docs/screenshots/)

现有命令从项目根目录执行。运行前核对脚本中的服务地址、账号、写入路径和数据影响。使用隔离环境，避免向线上发起压测或写入测试数据。

| 任务 | 入口 |
| --- | --- |
| 接口可用性与性能 | [冒烟](api-smoke.mjs) · [基准](api-benchmark.mjs) · [并发](api-concurrency.mjs) |
| 移动端布局 | [全站](check_all_pages_mobile.py) · [认证页](check_auth_mobile.py) · [认证页细节](check_auth_mobile_detail.py) |
| 页面流程与截图 | [test_app.py](test_app.py) 已从根目录迁入，命令为 python test/test_app.py |
| 集成与端到端测试 | [原有运行说明](../test-scripts/README.md) · [接口](../test-scripts/api_integration_test.py) · [并发](../test-scripts/concurrency_test.py) · [页面](../test-scripts/frontend_e2e_test.py) · [补充场景](../test-scripts/frontend_e2e_supplement.py) |
| 专项回归 | [体验升级](../test-scripts/experience_upgrade_smoke.py) · [简历优化](../test-scripts/resume_optimization_test.py) · [报告](../test-scripts/report-regression.cjs) |
| 数据库检查 | [性能分析](../test-scripts/sql_performance_analysis.sql) · [SQL 执行工具](../test-scripts/SqlRunner.java) |

部分历史脚本仍使用固定盘符，包括 test_app.py 的截图路径。运行前确认目标位置。两个目录保留原有分工，新增用例按相近场景归档。
