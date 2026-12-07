# NDX Invest

维护前请先读 [维护交接](HANDOFF.md)。

当前正式版：Android Production，当前手机安装包名 `com.ndxinvest.app.parallel`，应用名称 NDX Invest。

- [运维手册](docs/maintenance/OPERATIONS.md)：构建、安装、版本更新、故障排查与清理边界。
- [目录分类](docs/maintenance/FILE_MAP.md)：哪些是源码、证据、工具、产物。
- [本次清理记录](docs/maintenance/CLEANUP_2026-11-01.md)。
- [当前正式 APK](releases/current/NDX-Invest.apk) 与 [校验信息](releases/current/manifest.json)。
- [软件架构](docs/current/ARCHITECTURE.md)、[业务决策](docs/current/DECISIONS.md)。
- [定投/队列](docs/current/DCA_QUEUE_CALENDAR.md)、[写入恢复](docs/current/WRITE_RECOVERY.md)、[撤销回退](docs/current/TRANSACTION_UNDO.md)。

日常修改从 `app/`、`yjb/read/`、`frontend-v2/` 开始。持仓、交易和定投计划保存在本机，基金净值来自天天基金。

