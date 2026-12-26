# ModelScope 接入、实测与自动相册 · 1.21.0

## 当前可用结果 · 2026-12-23

推荐模型更新为 `Qwen/Qwen3.8-Flash-Next`。使用用户授权的凭据和内置 `demo/coast.jpg`，已成功返回中文画面描述、标题候选、构图观察和 `EDITORIAL` 封面建议。最终验证请求耗时 5.41 秒；这是一次样片请求的实测，不是延迟承诺，也不能代表私人相册的整体点评质量。脱敏记录见 [成功图文结果](ai/modelscope_verified_visual.json)。此前失败模型的记录保留在下方历史段落，不能据此认定用户的长期 Token 已过期。

Android 使用同一协议和输出解析，入口为“创作 → 影像分析与选片 → 右上角菜单”。连接设置中可点“使用实测推荐模型”，再保存或用演示图测试。旧用户已经保存的模型不会被静默覆盖。

1. 自动检索最近 36 张并计算基础技术评分；对推荐的最多 9 张做本机物体识别。此阶段调用 API 的次数是 **0**。
2. 主动点“云端解读前 3 张”后，按推荐顺序最多取 3 张。每张先查询 SQLite 缓存；未命中时发送一张最长边 1024px 的 JPEG 缩略图，即每张一次请求。不是全相册逐张上传。
3. 照片 ID、修改时间、文件大小、模型 ID 和提示词版本一致时直接复用本机结果，不重新请求 API。更换模型或照片变化会重新分析。
4. 页面逐张显示缓存或本次云端来源，保留部分成功结果，汇总新完成、缓存复用和失败张数。离开页面取消后续请求；已送达服务端的请求可能已经产生使用量。
5. 云端结果用于可编辑的标题和封面建议，不自动删除照片或替代用户选择。当前技术评分并非训练完成的审美评分；整本杂志仍由可控模板排版。

相似与重复的指纹检索也在本地运行，不需要逐图请求视觉语言模型。

## 历史 API 测试 · 1.17.0

本轮使用用户提供的凭据，连接用户指定的 `https://api-inference.modelscope.cn/v1`。凭据只进入临时进程环境，没有写入源码、配置文件或 APK。测试照片仅为应用内 `demo/coast.jpg`，未发送用户相册。

| 请求 | 结果 | 可复核记录 |
| --- | --- | --- |
| GET /models | 成功，43 个模型 | [目录结果](ai/modelscope_catalog_probe.json) |
| Qwen/Qwen3.5-35B-A3B 图文请求 | HTTP 400，has no provider supported | [结果](ai/modelscope_vision_probe.json) |
| Qwen/Qwen3.5-27B 图文请求 | HTTP 400，has no provider supported | [结果](ai/modelscope_vision_27b_probe.json) |
| OpenGVLab/InternVL3_5-241B-A28B 图文请求 | HTTP 401，user token expired | [结果](ai/modelscope_internvl_probe.json) |

因此本轮验证了目录访问与服务错误处理，没有成功验证看图、摄影点评或文案质量。第三个请求的过期响应与前两个提供方错误分别保留，不把它们统一归结为同一个原因。没有继续自动重试其他模型。

目录中还返回了 `PaddlePaddle/ERNIE-4.5-VL-28B-A3B-PT`、`Qwen/Qwen3.5-122B-A10B`、`Qwen/Qwen3.5-397B-A17B`，本轮未测试其图文推理。

社区模型页面和 API 推理目录是不同入口：社区存在 [Qwen3-VL-4B-Instruct](https://www.modelscope.cn/models/qwen/Qwen3-VL-4B-Instruct)，但本轮读取的该 API 目录未返回它。不能把可下载权重、目录列出和当前有推理提供方混为一谈。

探测脚本 [probe_modelscope.py](tools/probe_modelscope.py) 使用标准库，不依赖 Python OpenAI SDK；仅从进程环境读取 `MODELSCOPE_API_KEY`。可读目录或测试一个指定模型，输出有界、错误内容脱敏，不输出请求头或 Base64 图片。后续复测需使用有效的凭据与可用的视觉推理提供方。

## Android 原生接入

- `ModelScopeClient` 使用 Java HttpURLConnection 与固定官方 HTTPS 主机，提供目录读取、演示图测试、照片分析与错误处理；不引入 Python、Room 或额外模型 SDK。
- 入口位于“个人中心 → AI 连接”或“创作 → 选片参考 → AI 连接设置”。支持保存连接、读取目录、选择模型、演示图测试与清除本机凭据。
- 用户在应用内配置的凭据通过 Android Keystore AES-GCM 加密后保存在应用私有 SharedPreferences；不编译进 APK，也不在 UI 回显。Android Keystore 保存/解密全流程仍需专项设备验收。
- 自动相册检索不会触发云端上传。只有主动点击“云端解读前 3 张 · 优先复用缓存”才处理照片请求；图像先缩至最长边 1024px 并重新编码 JPEG，不携带原始 EXIF。每张输出最多 600 token，离开页面取消后续请求。
- 分析前再次验证素材是否被排除。结果按素材修改时间/大小、模型 ID、提示词版本缓存在 SQLite，避免同一输入重复上传。服务端模型 ID 对应的权重变更无法自动识别，未来需扩展模型版本或清缓存入口。
- 当前供应商结果字段为 caption、title_candidates、composition_notes、cover_style；解析错误、401/403、400、429、网络超时均给出明确提示，不自动切换模型或覆盖作品。
- [analysis-response.schema.json](ai/analysis-response.schema.json) 仍是后续完整后端分析契约提案；本轮直连接口采用上述较小字段集合，不宣称已经完成全部语义评分和坐标依据能力。

## 自动相册与排除规则

首次使用仍需 Android 系统相册权限，应用不能越过系统授权。完整授权后，回顾和本地分析自动读取，不再要求另开 `scan_enabled` 开关或逐张选择。Android 14 只授权部分照片时，只能检索该授权集合。拒绝权限后不反复弹窗；主动点击授权按钮可再次请求。

首页“筛选”按钮只在点击后打开。默认排除列表为空，即允许全部系统已授权相册；勾选的是要排除的相册，可一键恢复全部允许。照片和视频使用存储卷 + relative_path（缺失时退回 bucket_id）作为键，避免只按同名相册误排除其他目录。

自动扫描只读取 MediaStore 元数据，不为全相册复制原图。排除相册跳过索引更新，其已有索引也被查询条件屏蔽，不参与回顾、图库默认列表、地图检索、本地候选与云端自动选片。已有作品/记忆的独立副本与用户显式打开的待清理记录保留，不删除文件、不修改系统权限。

首页可见时监听 MediaStore 变化，800ms 防抖；返回页面时核对系统版本/代数与权限范围。完整授权且版本未变时跳过重复全量元数据扫描。部分授权重新核对，筛选版本变化强制失效缓存。OEM 不支持代数查询时退回节流扫描，不创建常驻后台服务。

选片参考从最近 36 张计算本地规则指标，推荐最多 9 张并做本机主体识别，不代表已经找出整个相册中“审美最佳”的 9 张。手动更换仅为可选入口。

## Toolkit 对比与采用方法

| 对照点 | Toolkit 中的实现 | 本轮采用与原因 |
| --- | --- | --- |
| 来源排除 | Keepix AppRepositoryImpl 中扩大查询量，再在 Kotlin 层过滤 excludedFolderPaths | MemoFrame 在 SQLite LIMIT 前执行排除；较少出现抽组后过滤导致数量不足，避免为填充小组过量取行 |
| 相册键 | Keepix 保存 folderPath；旧 MemoFrame 多以 bucket_name 展示 | 改为卷 + 路径键；界面仍显示名称和路径，同名文件夹可以分别设置 |
| 数据层 | Keepix 使用 Room、协程与 repository；拾光使用 Swift 状态模型 | 保留 Java ExecutorService、SQLiteOpenHelper 和 Activity/Fragment 生命周期，独立实现同类行为 |
| 自动同步 | 对照其权限范围和媒体快照缓存 | 使用 MediaStore 版本/代数、ContentObserver、防抖和权限范围失效，减少无变化时的重复扫描 |
| 质量分析 | Keepix 的 qualityScore 是清晰度/曝光规则，MemoFrame 当前也有启发式基线 | 继续明确标为规则参考；云端理解独立接入，不把它称为训练后的审美评分 |

对应本地文件：`Toolkit/Keepix-main/app/src/main/java/com/futureape/kanleme/data/repository/AppRepositoryImpl.kt`、`data/media/SimilarPhotoAnalyzer.kt` 与 `Toolkit/shiguang-main/App/Review/ReviewModel.swift`。本轮没有直接搬入 Kotlin/Swift 模块。

Android 官方说明要求在比较代数前确认 MediaStore 版本，版本变化需要重新同步；本轮将版本与代数一起纳入签名。[MediaStore 官方接口](https://developer.android.com/reference/android/provider/MediaStore.html)

## 验证边界

本轮已执行真实 HTTP 目录与失败图文请求、Java/XML 编译、JVM 规则测试和 SQLite 迁移/排除检查。未在 Android 设备上验证系统权限、MediaStore 变化监听、Keystore 与成功图文推理；无法声称线上 AI 点评质量已验收。

1.18 设备补验：相册排除独立数据库回归通过，未把该测试视为权限弹窗、MediaStore 变化监听或 Keystore 全流程验收。


## 1.19 复测（2026-12-23）

- GET /models 成功，仍返回 43 个模型。[目录记录](ai/modelscope_catalog_retry.json)
- 改用目录中的 PaddlePaddle/ERNIE-4.5-VL-28B-A3B-PT，仅发送内置海岸样图，HTTP 401 `invalid_model`，服务返回模型不存在或当前账户无权访问。[实测记录](ai/modelscope_ernie_retry.json)
- 端侧部分升级为真实 EfficientDet-Lite0 推理，并将技术评分和候选物体线索加入视觉模型请求。已成功实测本机推理，暂无成功的 ModelScope 构图文案结果。选片页面增加用推荐照片创建杂志，可选标题与封面风格，若有有效视觉模型输出可预填建议。
