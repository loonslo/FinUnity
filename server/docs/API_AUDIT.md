# FinUnity 接口整合审计

2026-12-02 整合前核对了 **56 个操作**，其中 53 个属于 `/api/v1`，3 个是运维探针。TestPilot 附件的 180 个操作中，56 个与正式服务完全匹配，其余 124 个来自归档原型（22 个规划、102 个其他）。当前契约见 [接口说明](API.md)。

## 本地实施结果

- Android 匿名 OCR 改用 `POST /api/v1/ocr/documents/{document_id}:archive`，收到清理确认后转换识别结果，并兼容 `raw_text=null`。旧版 Android 的 DELETE 需要更新 APK。
- Web 统一从 `GET /ledger/summary` 读取持仓、流水、分仓目标和来源。按账户筛选使用记录中的 `account_id`；目标和来源写接口继续提供。
- `POST /market/sync` 增加可选的行情明细、净值明细和汇率口径。原三个单独批量入口、公司行动和市场指标预留入口已移除。Android 配置将 `market_metrics` 标为关闭。
- 正式服务由 56 个操作降到 **47 个**。下文保留整合前的调用证据。生产使用量和已安装 APK 版本待核实，旧调用方应迁移后再发布服务端路由移除。

### 2026-12-02 本地验收

- Server 在 Windows 执行 `uv run --locked --extra dev pytest -q --basetemp .pytest_cache/api-consolidation-final`，142 项通过，有 1 项 Starlette/httpx 弃用警告。`uv run --locked --extra dev ruff check .` 通过。运行时、导出 OpenAPI 和接口说明逐条一致，共 47 项。测试覆盖匿名 OCR 清理、会话隔离、重复清理、扩展行情与净值明细、汇率缺失和路由退役。
- Android 使用本机 Gradle 8.13 和 Android SDK 运行 `:app:assembleDebug :app:testDebugUnitTest`，Debug APK 构建和 151 项单元测试通过，包含 Retrofit 清理方法、路径与响应回归。当前无已连接设备，真机截图与真实 OCR 上游未验收。
- Web 的账本、示例模式和上手流程相关 Node 测试 22 项通过，`npm run lint` 和 `npm run build` 通过。全量 `npm test` 为 42 项通过、2 项 SEO 测试失败，原因是原提交缺少 `web/docs/seo-pages.json`。浏览器与生产发布待验收。

核对依据：[业务路由](../src/finunity_server/v1_api.py)、[账户安全路由](../src/finunity_server/auth_api.py)、[Web 请求封装](../../web/src/api.ts)、[Web 页面调用](../../web/src/App.tsx)、[Web 认证流程](../../web/src/AuthPages.tsx)、[Android 网络契约](../../app/src/main/java/com/finunity/data/remote/FinUnityServiceApi.kt)、[容器探针](../Dockerfile)。

## 优先处理 Android OCR 清理契约

Android 的 `ScreenshotImportRepository` 在解析完成后调用 `DELETE /api/v1/ocr/documents/{documentId}`，清理失败会中止识别结果返回。Server 实际提供 `POST /api/v1/ocr/documents/{document_id}:archive`。本地验证旧 DELETE 返回 404，POST 已命中路由并在缺少会话时返回 401。[Android 识别调用链](../../app/src/main/java/com/finunity/data/repository/ScreenshotImportRepository.kt)

已发布 App 如仍使用 DELETE，可在有明确兼容需求时让旧方法转发同一清理逻辑，并按已安装版本安排下线。新的 Android 客户端可对齐现有 POST 路径。验收应覆盖有效匿名会话下的解析、对应文档清理和结果返回，同时验证越权及过期文档。Web 登录用户的软归档和匿名缓存清理应分别核验。

## 首批整合候选

| 优先级 | 操作 | 仓库内证据 | 处理条件 |
| --- | --- | --- | --- |
| 1 | `GET /holdings`、`GET /transactions`、`GET /me/goals`、`GET /sources` | 当前 Web 首先读 `GET /ledger/summary`，仅在识别到旧版响应且对应字段缺失时回退。另有 `listSources` 客户端封装，当前页面无独立调用 | 先结束 Web 对旧服务端响应的兼容。确认外部消费者是否依赖 `account_id` 过滤、独立目标字段或更轻的读取，再退役对应旧入口。独立目标读取与汇总在尚未保存过目标时的默认字段有差异 |
| 2 | `POST /market/quotes/batch`、`POST /funds/nav/batch`、`POST /fx/rates/batch` | Android 实际刷新只调用 `POST /market/sync`，Web 刷新走写入用户持仓的独立命令。仓库内没有三条明细接口的现行界面调用 | 以 `/market/sync` 承接所需最新值。先核对是否有消费者使用 OHLC/成交量、累计净值或 `CLOSE` 汇率口径。确需保留的字段可用可选扩展返回，汇率口径须有明确的实际数据语义 |
| 3 | `GET /corporate-actions`、`POST /market/metrics/batch` | 前者固定返回空事件，后者仅返回参考行情，大部分目标字段为 `null`。未发现产品页面消费 | 核对调用方和功能开关后从对外推荐列表撤下，采用兼容期退役。真实数据源与消费场景明确后再发布对应能力 |

这三组共 **9 个优先候选**。实际可减少的操作数取决于兼容窗口和调用数据。仓库内用量无法证明公网用量为零。

## 第二批候选与保留理由

| 范围 | 结论 |
| --- | --- |
| `POST /holding-imports` 与 `POST /holding-imports/{batch_id}:preview` | Web 首次导入连续调用建草稿和预览，可在新增的兼容入口或新版契约中让建草稿直接返回初版计划，减少一次往返。Web 确认前还会二次预览，需要继续支持重算。`commit` 保留独立的确认、版本检查和幂等提交。 `GET /holding-imports/{batch_id}` 有客户端封装但当前页面未调用，按是否需要跨会话恢复草稿决定 |
| `GET /accounts`、`POST /accounts`、`POST /accounts/{account_id}:archive` | 汇总的两个账户字段当前为空，无法代替账户读取。账户上下游仍有持仓、流水、转账和导出关系。先确认是否继续支持账户实体，再决定是否退役这一组 |
| `GET /app/config`、`GET /auth/config`、`GET /status` | Android 的配置仅见 Retrofit 声明，Web 在登录失败时重读公开认证配置，数据状态仅见服务端与测试。若确有配置归并诉求，可共用内部能力判断，外部接口仍需保留公开开关、会话版本门槛和运维状态的不同鉴权及语义 |
| `POST /instruments/resolve`、`GET /instruments/search` | 前者仅见 Retrofit 声明，后者由 Android 录入页面实际调用。搜索负责候选选取，批量解析负责归一化和歧义提示。若没有批量迁移或外部使用需求，可单独退役解析入口 |
| `GET /market/history`、`GET /funds/{fund_code}` | 仓库内未发现产品调用。历史当前只返回一个参考日期点，基金详情有资料分类语义。待确认对应产品需求后，决定隐藏、退役或接入真实数据 |
| 四个邮箱验证码操作 | 由 `EMAIL_AUTH_ENABLED` 控制，默认关闭。Web 有条件展示已存在邮箱账号的验证码登录。邮箱注册和邮箱重置只有客户端封装及兼容测试。旧账号补设用户名和旧邮箱密码迁移另有实际路径。先核对邮件开关、账号迁移量和是否还要开放邮件注册，再决定退役规模 |
| `GET /ocr/documents` | 提供用户级结果审计，目前 Web 导入使用解析直接返回的文档 ID。先决定产品是否需要识别历史页，再确定公开可见性或退役 |
| `/auth/session:refresh`、安全写入、账本写入与报价刷新 | Web 和 Android 已共用续期。改密、恢复、注销、导出、账本写入和软归档各自有权限、失败和审计语义。Web 的报价刷新会更新已保存持仓，Android 聚合同步返回参考数据，没有账本写入，保留两个操作 |
| `/health/live`、`/health/ready`、`/health/version` | 分别服务容器存活、部署就绪和构建核对，部署和测试有用途，保留独立入口 |

## 下线顺序

1. 对齐 Android OCR 清理，再以当前客户端版本验证 Web 与 Android 主流程。
2. 按方法和标准化路径确认生产用量及消费者，避免采集凭据或业务请求体。明确账本兼容窗口、账户需求和独立市场明细差异。
3. 先迁移或停用消费者，同步更新接口说明及 OpenAPI 弃用标记。按兼容窗口核对旧操作用量，再删除候选路由、相关客户端封装和测试。

## 整合前审计验证

- 2026-12-02 在 Windows、锁定依赖的 Server 环境执行 `uv run --locked --extra dev pytest -q --basetemp tmp/pytest-api-audit`，140 项通过，有 1 项 Starlette/httpx 弃用警告。首次运行因临时目录的父目录缺失，创建父目录后全量重跑通过。
- 从运行时生成 OpenAPI，补齐旧导出缺少的 `POST /me/profile` 和 `GET /health/version` 及已变更的就绪描述。核对运行时、导出文件和人工接口说明的操作清单。
- OCR 清理路径用本地 TestClient 验证路由匹配与鉴权。客户端真机、线上流量、生产部署和实际第三方行情/OCR 未在本轮验证。本轮交付为审计与契约文档，候选路由仍在运行时注册。
