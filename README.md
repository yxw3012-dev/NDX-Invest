# NDX Invest

Android 本地基金记账工具，支持持仓、买卖记录、定投计划及个人收益统计。Production 从天天基金获取正式净值。应用中的买入、卖出和撤销只更新本机账本，不向基金平台下单。

## 构建与验证

使用 JDK 17、Android SDK 36、Build Tools 36.0.0 和仓库自带的 Gradle Wrapper。前端契约测试可使用 Node.js 24。

```sh
./gradlew :yjb:read:test :app:testProductionDebugUnitTest :market:domain:test
./gradlew :app:assembleProductionDebug
cd frontend-v2
npm test
```

Production 可在「我的 → 数据管理 → 备份」一键导出完整备份：单个明文 JSON（格式 `ndx-invest-backup` v1），包含持仓、初始投入、买卖/撤销记录、定投计划、正式净值与行情缓存、提醒/外观设置及旧版数据；登录凭据、令牌和密钥不导出。文件含财务信息，请妥善保管。

调试包输出到 `app/build/outputs/apk/production/debug/`。默认 Production 包名为 `com.ndxinvest.app`。构建时添加 `-PndxParallelInstall=true` 可使用独立的 `com.ndxinvest.app.parallel` 包名。两者的数据互不共享。升级前核对包名与签名，不要卸载或清除原应用数据。

## 维护入口

- [Android 端](app/src/main/kotlin/com/ndxinvest/app/) 负责 WebView、加密存储、网络访问和后台调度。
- [交易模块](yjb/read/src/main/kotlin/com/ndxinvest/yjb/) 负责交易队列、定投、撤销和个人收益统计。
- [前端](frontend-v2/README.md) 包含页面、原生适配器和回归测试。直接打开 HTML 使用演示数据。
- [维护说明](docs/maintenance/OPERATIONS.md) 说明交易日历更新、迁移、净值缓存与撤销恢复。

**交易日历**已核验至 2026-12-31。2027 年资料目前仅包含部分休市日期。需要新年度日历的交易会等待核验，定投计划管理页会提前 30 天提醒。
