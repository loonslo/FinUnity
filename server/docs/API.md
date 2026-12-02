# FinUnity HTTP API v1

本页按服务端当前注册的 **47 个 HTTP 操作**（44 个业务操作、3 个运维探针）编写。业务路径省略 `/api/v1` 前缀，健康探针使用完整路径。联调可用 `http://127.0.0.1:8000`。开发环境提供 `/docs`、`/redoc`、`/openapi.json`，生产关闭这三个文档入口。请求字段的完整机器约束见 [OpenAPI 3.1](../openapi.json)，合并和退役建议见 [接口审计](API_AUDIT.md)。

## 调用约定

- **公开**入口无需 Access Token。**会话**入口接受 Android 匿名安装或已登录用户的 `Authorization: Bearer <access_token>`。**用户**入口要求登录用户的 Bearer，业务资源按用户隔离。
- 表中请求字段默认必填，`?` 表示可省略。POST 带请求体时默认用 JSON，截图识别使用 multipart。路径、查询、表单字段另行注明。
- 除健康探针外，表中的响应字段均位于 `data`。成功包络还有 `request_id`、`warnings`、`partial`、`server_time`。部分成功可返回 HTTP 200，按接口检查单项状态或 OCR 复核字段。可传 `X-Request-ID`，服务端回传该头。
- 业务错误包络为 `request_id`、`error {code, message, retryable, retry_after_seconds, details}`、`server_time`。请求模型校验失败实际返回 400 `VALIDATION_ERROR`，业务校验可返回 422。401 需检查会话，409 需区分版本冲突与幂等冲突，429 按存在的 `Retry-After` 退避。详见 [错误码](error-codes.md)。未注册路由等框架错误可能只返回 `detail`。
- 行情、净值和汇率通常为十进制字符串，日期用 `YYYY-MM-DD`。Web 账本的 `*_minor` 为金额乘 100 的整数，部分持仓数量及价格字段为 JSON 数字。未知值按字段约定用 `null`，客户端应保留数据来源及时间。
- 批量账本写入与导入用请求体的 `client_request_id` 做幂等，最多 100 字符。记录更新传读取时得到的 `version`，归档要求 `version ≥ 1`。账本批量写入原子提交，版本冲突时应先重读。幂等范围与有效期以各接口说明为准。

## 会话与账户安全

共有 **16** 个操作，本节包含登录、会话续期和账号生命周期。

| 操作 | 鉴权 | 业务用途 | 请求 | 响应 |
| --- | --- | --- | --- | --- |
| `POST /auth/session` | 公开 | Android 获取匿名安装会话，用于行情、证券搜索和 OCR | `installation_id` 8–200 字符、`platform=ANDROID`、`app_version` 1–30 字符、正整数 `version_code`、`device_locale?` 默认 `zh-CN`、`integrity_token?` 预留 | 会话令牌；维护中 503，安装/IP/全站超限 429 |
| `POST /auth/session:refresh` | 公开 | 为 Web 用户或 Android 安装续期 | `refresh_token` 20–1000 字符 | 新会话令牌；成功后旧 Refresh Token 失效，重放返回 401 |
| `GET /auth/config` | 公开 | Web 登录页发现邮箱验证码开关及 OCR 配置开关 | 无 | `email_auth_enabled, ocr_enabled` 布尔值 |
| `POST /auth/register` | 公开 | 创建用户名密码账号 | `username, password, password_confirmation, accept_privacy=true, accept_terms=true, display_name?` | 会话令牌、`user`、一次性展示的 `recovery_code`；用户名重复 409 |
| `POST /auth/password/login` | 公开 | 用户名密码登录，也支持旧邮箱密码账号迁移 | `username` 或 `email` 二选一、`password, client_request_id` | 会话令牌、`user`；迁移需求见 `user.requires_username` |
| `POST /auth/recovery/reset` | 公开 | 用恢复码找回账号 | `username, recovery_code`（16–200 字符）、`password, password_confirmation` | 会话令牌、`user`、新 `recovery_code`；轮换恢复码并吊销旧会话 |
| `POST /auth/email/code` | 公开，邮箱开关 | 发送邮箱注册、登录或重置验证码 | `email, purpose` 为 `REGISTER / LOGIN / PASSWORD_RESET`，`locale?` 默认 `zh-CN` | `expires_in`（秒），开发暴露开关开启时有 `dev_code` |
| `POST /auth/email/register` | 公开，邮箱开关 | 通过邮箱验证码创建兼容账号 | `email, code, client_request_id, display_name?, password?` | 会话令牌、`user`；消费 `REGISTER` 验证码 |
| `POST /auth/login` | 公开，邮箱开关 | 已有邮箱账号通过验证码登录 | `email, code, client_request_id`；兼容模型还接受 `display_name?, password?`，登录忽略两者 | 会话令牌、`user`；消费 `LOGIN` 验证码 |
| `POST /auth/password/set` | 公开，邮箱开关 | 通过邮箱验证码首次设置或重置密码 | `email, code, password, client_request_id` | 会话令牌、`user`；消费 `PASSWORD_RESET` 验证码并替换旧凭据 |
| `POST /auth/logout` | 用户 | 退出登录 | 无 | `logged_out=true, user_id`；撤销当前 Access Token 和该用户的 Refresh 会话 |
| `POST /me/password/change` | 用户 | 登录后验证旧密码并修改密码 | `old_password, password, password_confirmation` | 新会话令牌、`user`；吊销旧会话 |
| `POST /me/recovery/regenerate` | 用户 | 登录后验证密码并轮换恢复码 | `password` | 新会话令牌、`user, recovery_code`；吊销旧会话 |
| `POST /me/username` | 用户 | 已有邮箱账号补设用户名 | `username, password` | 会话令牌、`user, recovery_code`；用户名已设或被占用返回 409 |
| `POST /me:delete` | 用户 | 密码确认后注销账号并删除当前库中的用户业务数据 | `password` | `deleted=true`；旧会话失效 |
| `GET /me/export` | 用户 | 下载用户账本数据 | 无 | `exported_at, format_version, accounts, holdings, transactions`；按存储形态导出，包含归档记录 |

会话令牌包括 `access_token, token_type, expires_in_seconds, refresh_token, refresh_expires_in_seconds`。`user` 包含 `user_id, email, username, requires_username, display_name, language, base_currency, preferences_version`。新用户名 3–32 位，允许字母、数字、下划线、短横线，服务端转小写并限制系统保留名称。密码 8–128 字符，新密码确认字段必须一致。邮件验证码为 6 位数字，四个邮件开关入口默认返回 404。登录类接口中传入的 `client_request_id` 是兼容字段，重试仍可能消费验证码或签发新会话。

## 用户设置

| 操作 | 鉴权 | 业务用途 | 请求 | 响应 |
| --- | --- | --- | --- | --- |
| `GET /me` | 用户 | 恢复登录态并取得用户资料及偏好版本 | 无 | `user` 对象 |
| `POST /me/profile` | 用户 | 更新或清空显示名 | `display_name` 字符串，最多 100 字符，允许空串 | 更新后的 `user` 对象 |
| `POST /me/preferences` | 用户 | 保存语言、基础币种和主题 | `language` 为 `zh-CN / en-US`、`base_currency` 三位大写、`theme?` 为 `SYSTEM / LIGHT / DARK`，默认 `SYSTEM`，`version?` | `language, base_currency, theme, version` |
| `POST /me/goals` | 用户 | 保存风险偏好、周期与三桶目标 | `risk_profile` 为 `CONSERVATIVE / BALANCED / GROWTH / AGGRESSIVE`、`horizon` 为 `SHORT / MEDIUM / LONG`、`annual_return_target?, notes?, aggressive_pct?, balanced_pct?, defensive_pct?, version?` | 保存后的目标和版本；三桶为 0–100 整数，默认 `30/60/10`，合计 100 |

## Web 账本与持仓导入

| 操作 | 鉴权 | 业务用途 | 请求 | 响应 |
| --- | --- | --- | --- | --- |
| `GET /ledger/summary` | 用户 | 获取同一读事务的账本快照，供首页、持仓、流水和配置页统一读取 | 查询 `month?`，`YYYY-MM`，默认北京时间当月 | 账本快照，详见下方 |
| `GET /accounts` | 用户 | 独立列出活跃账户 | 无 | `items` 为账户对象列表 |
| `POST /accounts` | 用户 | 建立账户或修改账户资料、建账余额 | `account_id?, name, institution?, account_type, currency?, opening_balance?, version?`；类型 `BROKERAGE / FUND / BANK / CRYPTO / OTHER`，默认币种 `CNY`、余额 `"0"` | 账户对象；已有持仓或流水时修改币种返回 409 |
| `POST /accounts/{account_id}:archive` | 用户 | 软归档无活跃持仓、无关联流水的账户 | 路径 `account_id`，JSON `version` | 归档结果；存在活跃关联项时返回 409 |
| `POST /sources` | 用户 | 保存持仓或流水来源标签 | `source_id?, name, version?`；名称去首尾空格，1–100 字符 | 来源对象；创建时遇同名活跃来源直接返回已有项 |
| `POST /holdings:batch-upsert` | 用户 | 原子创建或更新手工录入、导入的持仓 | `client_request_id, items`，1–500 个持仓写入项 | `items` 为保存后的持仓对象 |
| `POST /holdings/{holding_id}:archive` | 用户 | 软归档已无关联流水的持仓 | 路径 `holding_id`，JSON `version` | 归档结果；仍有活跃流水返回 409 |
| `POST /holdings:refresh` | 用户 | 刷新当前用户已保存持仓的报价 | 无 | `status, updated_count`，按运行状态附 `unavailable_count?, attempted_at?, run_date?` |
| `POST /transactions:batch-upsert` | 用户 | 原子创建或更新流水 | `client_request_id, items`，1–500 个流水写入项 | `items` 为保存后的流水对象 |
| `POST /transactions/{transaction_id}:archive` | 用户 | 软归档流水 | 路径 `transaction_id`，JSON `version` | 归档结果 |
| `POST /holding-imports` | 用户 | 建立截图或手工行的导入草稿 | `client_request_id, document_ids?, rows?`；最多 20 个 OCR 文档、500 行 | 导入批次，初始 `status=DRAFT` |
| `GET /holding-imports/{batch_id}` | 用户 | 读取指定批次的草稿、计划或最终状态 | 路径 `batch_id` | 导入批次；无法访问返回 404 |
| `POST /holding-imports/{batch_id}:preview` | 用户 | 保存用户编辑的行并生成重复标的提示 | 路径 `batch_id`，JSON `version, rows`（1–500 行） | 导入批次，`status=READY`、新版本和每行计划 |
| `POST /holding-imports/{batch_id}:commit` | 用户 | 提交逐行决定，原子写入持仓及导入引用 | 路径 `batch_id`，JSON `client_request_id, version, rows`（1–500 行） | `batch_id, status, version, items`，`items` 为本次保存的持仓对象 |

### 账本对象

- **账户对象**包括 `account_id, name, institution, account_type, currency, opening_balance_minor, status, version, updated_at`。写入的 `opening_balance` 是最多两位小数的非负十进制字符串。建账余额保存在账户记录中。
- **来源对象**包括 `source_id, name, version, updated_at`。账本记录归档返回 `id, archived=true, version, updated_at`。
- **持仓写入项**要求 `name, asset_type, currency, quantity`。可带 `holding_id?, account_id?, source_id?, snapshot_date?, instrument_id?, average_cost?, metadata?, version?`。数量、单位成本为非负十进制字符串。类型为 `STOCK / ETF / FUND / LOF / REIT / BOND / CASH / CRYPTO / OTHER`。 `metadata` 支持 `current_price`、`risk_bucket`（默认 `BALANCED`）、`quantity_kind`（`UNITS / VALUE`）、`quantity_unit`、`cost_value` 等。
- **持仓对象**包括各关联 ID、名称、快照日期、资产类型、数量、单位、数量口径、均价、现价、币种、分桶、行情来源和时间、版本。额外有 `market_value_minor, cost_minor, unrealized_profit_minor, valuation_status`。普通单位型持仓缺价时按成本估计，缺成本时盈亏为 `null`。
- **流水写入项**要求 `transaction_type, amount, currency, occurred_at`，可带 `transaction_id?, account_id?, to_account_id?, holding_id?, source_id?, quantity?, price?, note?, version?`。类型为 `BUY / SELL / DIVIDEND / DEPOSIT / WITHDRAWAL / FEE / INTEREST / TRANSFER / OTHER`。金额为可带负号的十进制字符串。转账须提供两个不同的同币种账户。`note` 可存纯文本，Web 用 JSON 字符串传 `title, category, note`。
- **流水对象**包括 `transaction_id, account_id, to_account_id, source_id, transaction_date, transaction_type, category, title, amount_minor, currency, note, version, updated_at`。账户、持仓和流水读取对象中的类型值使用小写。
- **账本快照**包括 `month, base_currency, base, by_currency, excluded_currencies, records, goals, allocation, categories, generated_at, price_refresh, accounts`。当前资产由持仓（含 `CASH`）汇总，账户建账余额与流水不会修改当前持仓数量或现金快照。`month` 只筛选流水统计，`records.transactions` 仍包含全量活跃流水。基础币种汇总只计同币种，其他币种分列。`accounts` 和 `records.accounts` 当前固定为 `[]`。默认目标为 `risk_profile=BALANCED`、`horizon=LONG`、三桶 `30/60/10` 和 `version=0`。如需按账户筛选，用 `records.holdings` 或 `records.transactions` 中的 `account_id`。分桶结果包含当前金额、占比、目标占比、金额差和偏离，基础币种总资产为零时占比和评分为空。`categories` 为基础币种当月金额最高的六类收支及其整数金额。
- **报价刷新状态**为 `unconfigured / pending / success / partial / failed`。只有配置真实报价适配器才会写入有效报价。失败保留已有价格，成功写入会递增持仓版本。客户端随后可重读账本快照，获取最新汇总和刷新状态。
- **导入批次**包括 `batch_id, status, documents, rows, plan, version, created_at, updated_at`。预览计划包含 `row_id, action, candidate_holding_ids, needs_confirmation, already_applied`，按标的 ID 和币种给出候选，并检查已处理的文档行。提交行用 `ADD / UPDATE / SKIP`，可携带 `document_id, row_id, image_sha256, snapshot_date` 留存来源。`ADD` 和 `UPDATE` 按持仓写入项要求校验；更新还需 `holding_id` 和该持仓版本。无效决定或行数据返回 422。

### 报价适配器

Web 报价刷新和后台任务共用 `HOLDING_PRICES_URL` 指定的真实适配器，服务端可选用 `HOLDING_PRICES_TOKEN`。适配器接受 `POST` JSON，例如：

```json
{"instruments":[{"instrument_id":"XSHG:510300","currency":"CNY"}]}
```

返回对象的 `items` 以 `instrument_id, currency, price, as_of, source` 表示报价。价格须有限非负，时间带时区，标的和币种必须匹配。超过七天或未来的报价不落库。后台按北京时间配置时段检查，当天收盘后成功则停止重复刷新，运行依赖服务常驻。

## Android 配置、证券与市场参考数据

本节均接受 **会话** Bearer。证券和市场查询由内置参考提供器支撑。历史行情只提供联调样本。

| 操作 | 业务用途 | 请求 | 响应 |
| --- | --- | --- | --- |
| `GET /app/config` | 读取 Android 版本、维护态、功能与限额 | 查询 `platform=ANDROID, version_code`（正整数） | `minimum_supported_version_code, latest_version_code, maintenance, features, limits, privacy_policy_url`；版本低时附 `CLIENT_UPDATE_REQUIRED` 警告 |
| `GET /instruments/search` | 按名称或代码查找并选择稳定标的 ID | 查询 `q` 1–100 字符，`types?, markets?` 为逗号分隔过滤器，`limit?` 1–100 默认 20，`cursor?` | `items` 为证券对象，`next_cursor=null`；当前没有分页 |
| `POST /instruments/resolve` | 批量归一化已有代码并显式返回歧义 | `queries` 1–100 项，每项 `client_ref, text, type_hint?, market_hint?` | `items`，每项 `client_ref, status, instrument, confidence, candidates, review_reasons`；`RESOLVED / AMBIGUOUS / NOT_FOUND` |
| `POST /market/sync` | Android 一次刷新股票、基金净值和汇率 | `client_request_id, base_currency, instruments?, fx_pairs?, include?, allow_delayed?`；标的最多 100、货币对最多 20，`fx_rate_type?` 为 `MID / CLOSE`（默认 `MID`） | `instruments, fx_rates`；同会话主体的缓存期内，相同 ID 与内容重放业务结果，内容变化返回 409 `IDEMPOTENCY_CONFLICT` |
| `GET /funds/{fund_code}` | 查询基金主数据与分类 | 路径 `fund_code`，保留六位基金代码的前导零 | 证券对象及 `fund_type, qdii, exchange_traded, benchmark, management_company, inception_date, purchase_status, purchase_limit, suggested_bucket, source, as_of_date`；未知基金 404 |
| `GET /market/history` | 读取单标的历史数据的联调样本 | 查询 `instrument_id, start_date, end_date, interval?, adjustment?, cursor?`；默认 `1d / TOTAL_RETURN`，接受 `NONE / SPLIT_ADJUSTED / TOTAL_RETURN` | `instrument_id, interval, adjustment, items, next_cursor=null`；最多返回 2026-08-28 单个参考行情点，日期范围外为空。当前回显间隔与复权，未执行重采样、复权或分页 |
| `GET /status` | 查看服务数据能力的声明状态 | 无 | `status, capabilities, incidents`；市场能力固定降级，OCR 按提供器配置判定，该字段与启用开关分别计算 |

- **证券对象**包括 `instrument_id, symbol, canonical_symbol, name, short_name, type, market, currency, status, aliases, fund_code`。
- **同步标的项**要求 `client_ref, asset_type`，以及 `instrument_id` 或 `input_code` 至少一个。返回 `client_ref, status, instrument, value, error`。 `value` 包括 `value_type, current, previous_close, value_date, source_time, received_at, quality, delay_seconds, source`。 `base_currency` 是三位大写币种输入，服务端按 `fx_pairs` 提供汇率。 `include` 可传 `QUOTE_DETAILS` 或 `FUND_NAV_DETAILS` 获取对应明细。旧的 `include` 值和 `allow_delayed` 继续参与请求指纹。
- **行情明细** `quote_details` 包含 `instrument_id, status, last, previous_close, open, high, low, volume, currency, market_status, source_time, quality, source`。**基金净值明细** `nav_details` 包含 `instrument_id, fund_code, name, unit_nav, accumulated_nav, previous_unit_nav, nav_date, currency, value_type, estimated_nav, estimated_at, source_time, received_at, source`。参考提供器返回预置日期的数据。
- **汇率请求项**包括 `client_ref, base, quote`，币种为不同的三位大写码。**汇率响应项**包括 `client_ref, status, pair, rate, rate_type, source_time, received_at, quality, source, error`。目前参考提供器以同一预置值返回 `MID` 和 `CLOSE`，并回显所请求口径。同币种换算由客户端处理。
- **历史数据点**包括 `date, open, high, low, close, previous_close, adjusted_close, volume, currency, source`。数据用于标的走势联调。

同步最小请求示例，需先获取会话令牌：

```json
{
  "client_request_id": "sync-example-001",
  "base_currency": "CNY",
  "instruments": [{"client_ref": "asset-1", "instrument_id": "XSHG:600519", "asset_type": "STOCK"}],
  "fx_pairs": [{"client_ref": "fx-1", "base": "USD", "quote": "CNY"}]
}
```

## OCR 截图识别

| 操作 | 鉴权 | 业务用途 | 请求 | 响应 |
| --- | --- | --- | --- | --- |
| `POST /ocr/holdings:parse` | 会话 | 将持仓截图转为待复核数据，供 Web 导入或 Android 本地保存 | multipart `image, client_request_id, locale?, default_currency?, broker_hint?, parse_mode?`；默认 `zh-CN / HOLDINGS` | `document_id, document_type, image_sha256, broker, as_of_date, rows, unparsed_blocks, warnings` |
| `GET /ocr/documents` | 用户 | 查询当前用户的活跃识别文档元数据 | 无 | `items`，每项 `document_id, created_at, as_of_date, broker, row_count, warnings, version` |
| `POST /ocr/documents/{document_id}:archive` | 会话 | 清理匿名识别结果，或软归档用户识别文档 | 路径 `document_id`，无请求体 | `deleted=true` 表示清掉对应缓存或完成软归档；记录不存在、已无可清理项或不属于当前主体时返回 404 |

上传支持 JPEG、PNG、WebP，默认最大 10 MiB、20 MP，最短边 480 像素。原图在内存中处理。匿名识别结果仅在有容量和 TTL 的内存缓存中保留，用户结构化结果写 SQLite。缓存命中按主体、请求 ID、图像摘要和识别选项匹配。登录用户还有持久化重放检查，同一用户请求 ID 绑定图像摘要。软归档保留数据库记录。Android 收到解析响应后立即调用归档接口清理匿名缓存，确认后再转换识别行。

每行返回 `row_id, name, security_code, asset_type, quantity, quantity_unit, quantity_kind, current_price, market_value, total_cost, currency, confidence, review_reasons`，以及当前保留字段 `raw_text, field_confidence, bounding_box`。 `security_code` 包含原始代码、规范代码、标的 ID、市场、状态、置信度、候选项和复核标识。图片缺少成本时 `total_cost=null`，数量乘价格与市值偏差超过 1% 时附 `VALUE_MISMATCH`。识别开关关闭时返回 503，预算超限 429，图片可读但无持仓时 422。

## 运维探针

探针均为公开入口，无参数，响应直接返回 JSON 对象。

| 操作 | 业务用途 | 响应 |
| --- | --- | --- |
| `GET /health/live` | 容器存活检测 | `status="ok"` |
| `GET /health/ready` | 验证 SQLite 可读且可取得写锁，并检查 OCR 配置 | `status, checks`；数据库故障为 503 `not_ready`，OCR 已启用但缺少配置时为 200 `degraded`，其余就绪为 200 `ready` |
| `GET /health/version` | 验证正在运行的服务构建 | `service, version, git_sha, build_time`；未注入的构建标识为 `unknown` |
