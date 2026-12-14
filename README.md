# 面试达人 · 项目导航

开发前先看 [协作规范](AGENTS.md)，再按 [全站 V1.x 排期](docs/技术文档/面试达人-全站V1.x小版本开发排期与验收清单.md) 或 [简历专项排期](docs/技术文档/面试达人-AI简历优化前后端开发排期与修改清单.md) 定位任务。两条路线独立编号。

| 要做的事 | 从这里开始 |
| --- | --- |
| 派一项开发任务 | [启动话术、分工和任务卡](docs/技术文档/多Agent协作流程与任务卡模板.md) · [一次真实交付记录](docs/测试文档/M01-V13-01-首页看板协作复验.md) |
| 查需求、接口、原型或历史报告 | [文档总索引](docs/README.md) |
| 开发前端 | [Front](Front/) · 在此目录运行 npm run dev，构建用 npm run build |
| 开发后端 | [Backend](Backend/) · Java 17，在此目录运行 mvn test |
| 联调与回归 | [测试入口](test/README.md) · 覆盖 test 与 test-scripts 两个目录 |
| 查迁移及回滚脚本 | [SQL 索引](sql/README.md) · [数据库辅助工具](scripts/db/) |
| 部署服务 | [部署入口](deploy.sh) · [Redis 部署说明](deploy/redis/README.md) · [部署检查表](docs/技术文档/deployment-checklist-2026-12-11.md) |
| 核对交付物 | [releases](releases/) · 按批次选取文件，勿整目录分发，内含私有配置 |
| 制作产品演示 | [my-video](my-video/) · [独立演示工程](my-video/presentation/) |
| 排查本地运行问题 | [logs](logs/) · 日志归档，分享前先脱敏 |

## 文件放置约定

- 根目录保留工程、工具配置、协作说明和已有部署入口。业务代码与单元测试随各自工程维护。
- 需求、原型、报告进入 docs 的对应分类。数据库迁移放 sql，维护工具按用途放 scripts 的子目录。新增文件同步更新相应索引。
- 本次归档将 UI 原型移到 [docs/UI](docs/UI/)，根目录的 test_app.py 移到 [test/test_app.py](test/test_app.py)，已有 debug.log 移到 logs。外部快捷方式若引用旧位置，请使用新路径。
