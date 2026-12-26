# V1 实施与验证记录

> 此页保留课程阶段的设计与记录。当前入口和方法见 [1.22 答辩导航](DEFENSE.md)，重构后验证见 [整理清单](REFACTOR.md)。

## 1.22.0 · 2026-12-24

- Java 客户端的 Debug、AndroidTest 和 JVM 构建通过。当前版本 1.22.0 / 24，数据库版本 14。17 项 JVM 单元测试通过。
- `python docs/tools/verify_social_schema.py` 九项 SQLite 验证通过。新增 V13 → V14 跨行程复用同一张照片、保留老照片关联及备注、删除站点保留照片和外键检查。
- `python -m unittest discover -s server -p test_community.py` 两项独立 HTTP 流程通过，含双账户共享相册邀请、待接受禁读、只读禁写、改成协作后贡献、读取照片、禁止移除他人贡献、撤权后拒绝读取图片。邮箱采用测试投递器。
- 本地开发服务与隔离集成测试服务均已更新。开发环境保留原 SQLite 数据库，健康检测成功。生产环境及公网 HTTPS 待部署。
- 模拟器使用内置视频做 1 秒 AVC 编码、动态 JPEG 封面解码、动态照片二次导入和循环 GIF 解码。配对 Live Photo 的视频可用作普通输入。未验证全部品牌系统相册与 HEIC 实况播放。媒体导出当前为静音。
- Android 设备测试过程中发现 HTTP 响应中途终止，先后在读取共享图片和列表时发生。补充按响应长度读取、拒绝不完整数据，并将开发服务改为 HTTP/1.1 持久连接，避免每个响应都立刻关闭网络连接。
- 最终版 19 项 Android 设备回归通过。包含创作手账→海报真实预览、手动行程与导入回滚、地图首页与城市手账、动态媒体往返、图库与导航返回、时间范围、城市识别、基础评分响应解析、GPS 索引和 HTTP 客户端。客户端在隔离数据库创建共享相册、上传内置样片、读取照片进行逐字节校验、移除照片并删除测试相册。最终运行耗时 94.935 秒。
- 两个真实测试用户的权限判断由服务端集成测试覆盖，Android 设备联网测试在单个模拟器使用隔离账号完成。正式公网、两台实体手机并行测试、长时间运行的网络可靠性尚待验收。
- 核心测试为受控素材和特定模拟器上的回归。城市分辨率依赖地理编码服务，行程地点匹配为文字优先排序。系统地图承接单站搜索，内部路线保留实际坐标。

## 1.21.0 · 当前验收 · 2026-12-23

- `assembleDebug`、`testDebugUnitTest`、`assembleDebugAndroidTest` 构建成功，版本 1.21.0 / versionCode 23。17 项 JVM 测试零失败，新增城市行政层级回退、名称规范化与异地同名城市区分。
- 10 项 Android 设备回归全部通过（56.973 秒）：地图封面持久化及聚合优先级、旧城市缓存迁移与重复照片统计、竖图和全景图原比例、游客入口及图库工具返回、图库日期确认、杂志空日期范围、图库大图跨分页返回、手势比较、模型输出解析、邻近日捏合和热力图布局。
- 图库返回测试初次失败在日期封套展开后的点击目标；加入完整视口定位后单项和最终全套通过。未捕获用户手机原始崩溃堆栈；修正的生命周期保护不能代替厂商手机专项验收。
- `python -m unittest discover -s server -p test_community.py` 两项 HTTP 综合测试通过。覆盖双账号关系及图文权限、互动通知，以及假邮件投递器下的验证码限流／错误码、邮箱注册／登录、密码重置、会话刷新及撤销、账号删除。未测试真实 SMTP 邮件可达性。
- `python docs/tools/verify_social_schema.py` 八项 SQLite 迁移／约束检查通过。
- 最新 APK 与测试包覆盖安装成功，保留已有数据。开发服务 127.0.0.1:8765 以原数据库重启，`/v1/auth/capabilities` 返回 `email_codes: false`，与尚未配置 SMTP 的状态一致。公网服务与 Docker／Caddy 证书尚未验收。
- ModelScope 对内置海岸图的真实图文请求已成功，Qwen/Qwen3.8-Flash-Next 最终验证耗时 5.41 秒，记录见 `docs/ai/modelscope_verified_visual.json`。Android 输出解析通过设备测试；本轮未把私人相册发送到云端，也未对所有网络错误和取消时序做真机验收。
- 地图城市覆盖率依赖手机系统地理编码；低精度国界只用于粗略离线归属。GPS 缺失、服务无响应或不返回城市时保持未知。真机万张图库扫描、地名可用率及首次补齐耗时仍需验收。
- 对源码、文档、服务脚本及最终 APK 全成员检查 ModelScope Token 格式，未发现匹配的明文凭据。该格式检查不等于通用安全审计。


## 1.19.0 · GPS、相似照片、HTTP 社群与端侧模型

- 完整构建 70 个任务成功，15 项 JVM 测试通过。SQLite 8 项迁移/约束检查通过，包含 V13 检查记录和指纹字段。
- Android 模拟器 7 项回归全部通过，包含真实 EXIF 写入读取、无 GPS 缓存跳过、手动坐标保留、跨批次/跨相册完全重复、MediaPipe 真实推理、Android Keystore 会话与 HTTP 注册登录发布注销、邻近日捏合/热力图、Timeline 与相册排除。
- Python 服务端 HTTP 集成测试通过，验证两独立账号关系变化、图片权限、屏蔽、点赞幂等、评论通知与退出登录。测试数据库独立于正式开发数据库。
- 实测本地模型返回 COCO 类别并有置信度；更新 MediaPipe 至 0.10.29 后 x86_64 模拟器加载成功。APK 已安装，版本 1.19.0。
- 真机海量原图、各厂商媒体授权和存储提供方、线上系统推送、成功 ModelScope 推理仍待验收。

## 1.18.0 · 足迹、布局与回顾回归

- `assembleDebug`、`testDebugUnitTest`、`assembleDebugAndroidTest` 完整构建通过，15 项 JVM 测试无失败；SQLite 脚本验证 7 项通过。
- Android 模拟器：AlbumRulesStoreTest 使用独立数据库，验证排除前后抽组、恢复和素材行保留。
- ReviewLayoutTest 验证真实双指捏合进入 DayStackActivity，以及热力图尺寸和实际空日期像素绘制。初次运行复现窗口空指针、随后复现网格宽度问题；已据此修复并重跑通过。
- 最终设备回归 3 项全部通过：相册排除、真实捏合与热力图绘制、Timeline 月导航与年份/月份切换；移除旧按钮的可见性断言通过。
- 证书核对后使用原有调试证书覆盖安装，现有应用数据保留。应用版本 1.18.0 / versionCode 20。
- 凭据模式扫描：源码/文档与 APK 成员均未发现用户提供格式的明文 token。
- 尚未验证所有 OEM 媒体权限、真实 GPS/地理编码、超大图库性能和成功云端视觉推理；不把离线地图当成街道 SDK。

## 1.16.0 · 日期范围与杂志封面

- assembleDebug、testDebugUnitTest、assembleDebugAndroidTest 完整重建成功，70 个任务完成。APK 1.16.0 / versionCode 18。
- 共 12 项 JVM 测试通过，包含 ReviewRange 的包含结束日/闰日/倒序校验和 PhotoSignals 的像素事实/非法尺寸校验。
- `python docs/tools/verify_social_schema.py` 共 6 项迁移与约束检查通过，包含 V11 默认封面风格和旧杂志数据保留。
- ReviewLibraryTest 新增时间窗口与往年日期断言，只完成测试包编译；本轮未在设备上执行。真实 UI 比例、封面读写和导出仍需设备验收。模型推理和训练不在已验证范围内。

## 1.15.0 · 活动热力图、回顾入口和社群示例

- assembleDebug、testDebugUnitTest、assembleDebugAndroidTest 完整重建通过，70 个任务执行完成。版本 1.15.0 / versionCode 17。
- 8 项 JVM 测试通过，含 3 项每日活动连续天数规则测试。
- `python docs/tools/verify_social_schema.py` 共 5 项测试通过，覆盖全新 V10、既有数据保留、历史记录补入、唯一键与级联约束。
- 视频测试已改为“首页选择视频 → 开始视频回顾 → 返回首页”，仅编译，未在设备上运行。未进行截图或录屏，视觉效果和触摸交互仍待设备验收。

## 1.14.0 · 本机社群与回顾入口调整

- 完整执行 assembleDebug、testDebugUnitTest、assembleDebugAndroidTest，70 个任务成功。APK 1.14.0 / versionCode 16，JVM 测试共 5 项通过。
- 四项真实 SQL 脚本测试通过，检查 V9 新装完整性、V8 数据升级、唯一键和级联删除等约束。该检查使用 Python SQLite 内存数据库，不等同于 Android 仓库与 UI 测试。
- 视频设备测试已切到回顾内部 RadioButton 入口，测试 APK 可编译。本轮未连接设备运行，账户编辑、选片、草稿恢复和瀑布流视觉仍需设备验收。未录屏。

## 1.13.0 · 布局修正与地名显示

- 执行 `:app:assembleDebug :app:testDebugUnitTest --rerun-tasks`，41 个任务执行完成，构建通过。APK 版本 1.13.0，versionCode 15。
- 新增 RecallRulesTest 的 2 项测试通过：往年同月同日且年份更早；坐标/推算占位隐藏，保留正常地名。原有 DHashTest 也通过。
- ADB 枚举时提示 `could not read ok from ADB Server`、`failed to start daemon`，没有取得设备连接。本轮没有安装、截图或录屏，尚需设备核对布局与手势。

## 1.12.0 · 主题记忆与世界足迹

- 离线执行 `:app:assembleDebug --rerun-tasks`，Java 编译、资源合并和 APK 打包通过。APK 版本为 1.12.0，versionCode 为 14。
- 本轮未连接模拟器，因此尚未在设备上核对布局、捏合和地图触点；未录屏。

## 1.11.0 · 首页森林渐变与扇形回顾

- 执行 `:app:assembleDebug`（离线依赖缓存），Java 编译、资源合并和 APK 打包通过。首次构建因 `video` 字符串与 `organize.xml` 重复而失败，移除重复定义后通过。APK 版本 1.11.0，versionCode 13。
- 安装到已在运行的 `emulator-5570`（Android 15，API 35）：`adb install -r` 返回 Success，`am start` 启动成功。
- 截图确认首页呈现：深绿渐变整屏、顶部玻璃胶囊（范围下拉 + 待清理 + 设置）、扇形三层照片卡、组数行、白色「开始回顾」胶囊按钮、「打开图库」入口，以及底部五项导航（回顾、图库、记忆、创作、视频）。
- 扇形副卡初始偏移 46dp 时几乎被主卡遮挡，调整为 76dp 横向偏移加 10dp 纵向偏移后，左右副卡可见。
- 本轮未执行单元测试和设备测试；视频页、图库、记忆与创作页仅确认导航入口存在，未逐页核对呈现。

## 1.10.0 · 布局与搜索

- 使用 Gradle 9.5.0、AGP 9.3.3、JDK 25 和 SDK Platform 37 执行 `:app:assembleDebug`，Java、资源编译和 APK 打包通过。APK 位于 `app/build/outputs/apk/debug/app-debug.apk`，版本为 1.10.0，versionCode 为 12。
- 构建使用从本机缓存复制到工作区的离线 Gradle 依赖。Android 插件提示内置 Kotlin 选项已弃用，当前构建仍可完成。
- ADB 枚举未返回设备列表，本轮未安装 APK，也未在模拟器核对页面实际呈现和手势。未录屏。

验证日期为 2026 年 12 月 9 日。构建环境为 Windows、Android Studio JBR 25、Gradle 9.5.0、AGP 9.3.3、SDK Platform 37、Build Tools 36.0.0。Java 语言级别 17，minSdk 30，targetSdk 36。设备测试使用 Medium_Phone 模拟器、Android 15（API 35）、x86_64。

## 分阶段结果

| 阶段 | 主要文件 | 实际执行及结果 |
| --- | --- | --- |
| M0 | `MainActivity.java`、`MemoryDb.java`、`docs/db/schema_v1.sql`、Gradle Wrapper | 构建、安装和首页启动成功。设备测试验证十张业务表、外键、SQLite 完整性和重开持久化。 |
| M1 | `media/`、`LibraryFragment.java`、`MediaActivity.java` | 构建、单测和设备测试成功。合成图重复扫描不重复插入，收藏得以保留。滑动整理的状态撤销和回收候选的收藏保护通过。 |
| M2 | `memory/`、`AssetStore.java`、`MemoryActivity.java`、`MemoryFragment.java` | 构建、安装和设备测试成功。测试覆盖候选、转义搜索、素材复用、拆分／合并、封面更新、删除事件和原图保留。 |
| M3 | `story/`、`StoryActivity.java`、`CropView.java`、`CreateFragment.java` | 构建、安装和设备测试成功。草稿重开后可恢复旋转和裁剪。JPEG 双图及 PNG 时间轴成功输出，源文件字节不变。 |
| M4 | `revisit/`、`RevisitActivity.java`、`RecallActivity.java`、`AlignmentView.java`、组件 XML | 构建、安装和设备测试成功。验证闰日、隐藏日期／事件和回访引用。后续界面测试用模拟器相机实拍，操作滑杆并保存到事件。桌面组件通过启动器添加，摘要和点击跳转已核对。 |
| M5 | `ArchiveActivity.java`、`SettingsActivity.java`、`MemoFrameApp.java`、隐私备份规则、设备回归测试、README 和开源资产 | 完成作品档案、系统分享、主题和回顾设置、统计和许可声明。最终 APK 构建与安装通过，单测和 Lint 通过，ADB 直跑完整设备套件。 |

## 构建与回归命令

```powershell
.\gradlew.bat :app:assembleDebug :app:assembleDebugAndroidTest :app:testDebugUnitTest :app:lintDebug
.\gradlew.bat :app:connectedDebugAndroidTest
adb -s emulator-5554 install -r app\build\outputs\apk\debug\app-debug.apk
adb -s emulator-5554 install -r app\build\outputs\apk\androidTest\debug\app-debug-androidTest.apk
adb -s emulator-5554 shell pm grant com.memoframe.app android.permission.READ_MEDIA_IMAGES
adb -s emulator-5554 shell pm grant com.memoframe.app android.permission.CAMERA
adb -s emulator-5554 shell am instrument -w -r com.memoframe.app.test/androidx.test.runner.AndroidJUnitRunner
adb -s emulator-5554 shell am start -W -n com.memoframe.app/.MainActivity
```

- 最终构建及 Lint 命令退出码为 0。JUnit 单测 1 项通过。Lint 0 个错误、38 条警告。剩余警告包括依赖新版本、中文文案本地化和 API 版本属性等。
- M0–M4 的 Gradle 设备测试任务均曾成功完成。M5 组合执行的 Gradle 设备任务在相机测试时中断，报告测试进程退出。模拟器随后也曾返回离线。使用同一份测试 APK，ADB 直接运行 AndroidJUnitRunner 完成 8 项设备测试，结果为 `OK (8 tests)`。
- 先后完成 API 35 的完整授权、部分授权与重选，以及拒绝后打开系统 Photo Picker。待清理端到端测试用独立合成图分别取消和确认系统对话，核对实际 `IS_TRASHED` 及队列。
- 压测用 1,000 张合成素材验证分页，单批成功分析 500 张。最终实测的 SQL 首屏查询暖耗时 2 ms，500 张分析 3,813 ms，含 4,096 × 3,072 源图的六图时间轴渲染 51 ms。渲染后进程 PSS 采样为 92,585 KB。SQL 用时和采样数据不能代替图形界面首屏时延、帧率或内存峰值。

- 使用标记为 MemoFrame_V1_Test_Event 的合成素材，实走影像库 → 记忆事件 → 时间轴草稿 → PNG 导出 → 作品档案。强制停止再启动，档案仍显示对应草稿及 PNG 作品。作品可打开系统分享面板。验证深色主题切换和四入口导航，再恢复系统主题。

## 验收边界

API 30 和 33 真机／模拟器运行、实体手机相机和 OEM 桌面行为尚未实测。系统回收部分成功、磁盘耗尽、长时峰值、相机旋转与拒绝后的深度流程、TalkBack 等需单独验证。桌面组件按默认隐私边界展示文字摘要。合成媒体测试地点仅为测试模拟器。

开源来源、版本选择与授权见 [依赖与开源说明](DEPENDENCIES.md)。运行与安装见 [工程说明](../README.md)。

## V1.0.1 界面和演示相册

- 使用 Java、原生 XML、RecyclerView 和 Glide 实现新版首页、影像网格、缩略图多选及档案分栏。SQLite 结构保持 V1。
- 四张生成照片构成六张私有演示素材，包含两组日期及用于识别的重复样片。用 AndroidJUnitRunner 检查了导入幂等、保留原有收藏及日期、两组候选和文件可解码。
- 实走候选记忆、缩略图选片、生成双图草稿、导出 PNG、档案查看及分类过滤。相似建议识别出了两组。
- 待清理仍需 Android 系统确认。V1.0.1 允许在弹出系统确认前选中一部分照片。设备测试验证取消时保留队列，确认时只回收点选的测试图，另一张待清理测试图不受影响。
- 在 Android 15 模拟器用 `adb install -r` 覆盖安装调试 APK。签名校验通过，包中包含 arm64-v8a、armeabi-v7a、x86 和 x86_64 的原生库。最低系统为 Android 11（API 30）。本轮无实体设备连接。
- 最终构建和 1 项单测通过。Lint 0 个错误。API 35 用 ADB 直接运行完整 AndroidJUnitRunner 套件，结果为 OK (9 tests)。

## 1.1.0 课程版 · 2026 年 12 月 16 日

沿用 JBR 25、Gradle 9.5.0、AGP 9.3.3、Java 17、SDK 37。使用 Android 15（API 35）Medium_Phone x86_64 模拟器的只读实例，使用内置样片和测试合成图。

- 离线执行 `gradlew.bat --offline :app:assembleDebug :app:assembleDebugAndroidTest :app:testDebugUnitTest :app:lintDebug` 成功。1 项本地单测通过。Lint 0 个错误、41 条警告，涉及部分高版本 XML 属性、兼容性、依赖更新、文案等。调试 APK 通过 apksigner v2 签名校验。
- 早期两轮设备测试被外部停止应用打断。关闭多余的模拟器实例，拒绝上轮残留的系统回收弹窗，单独复测回收成功。覆盖安装最终两个 APK 后运行完整 AndroidJUnitRunner，结果为 `OK (10 tests)`，用时 23.206 秒。
- 新增断言覆盖智能相册规则重读和收藏变化、同名保护、相册名与事件标签搜索、通配字符字面匹配、关联去重、指定日期、批量珍藏和撤销。验证四格模板拒绝照片不足、重开草稿、四角像素顺序、PNG 导出和原图不变。测试套件同时覆盖千图分页、相似分析、CameraX 模拟拍照和系统回收选择。
- 手动验证了演示相册、跨日期四张有序选择、四格草稿、导出到系统相册与档案、上滑珍藏、右滑保留、两步撤销、智能相册保存和重新打开。查看[五张模拟器截图及演示步骤](COURSE_DESIGN.md)。
- 本轮未在实体手机或其他 Android 版本上验证，未重新验收桌面组件、厂商相册和所有权限组合。课程工程沿用原有 WorkManager 与 AndroidX，未新增运行依赖。

### Windows 预览脚本

单独打开了 Android 15 可交互窗口，并将 `preview.ps1 -Attach` 连接至该实例。另在独立临时模拟器上从解压的源代码验证自动部署。首次离线构建、安装、启动合计约 37 秒。仅修改测试副本的 `strings.xml` 后，脚本自动运行第二轮，构建至启动耗时 9.7 秒，模拟器截图确认新标题已显示。该时间不含检测和等待保存稳定的延时。关闭测试实例后，其监听进程已退出。实测耗时只代表本机本轮环境。

## 1.2.0 回顾重构 · 2026 年 12 月 16 日

- 调试 APK 和测试 APK 离线构建成功，apksigner v2 校验通过。1 项本地单测通过，Lint 0 错误、46 警告。API 35 只读模拟器完整 AndroidJUnitRunner 结果为 `OK (12 tests)`，用时 61.844 秒。
- 新增从 V1 升级、珍藏保留、筛选、隐藏日期和回顾历史重置测试。两张临时系统图测试左右翻页、双击珍藏、收起工具栏、时间轴切换、移出和撤销，以及复核后取消系统回收。另有测试验证只回收明确选中的临时图片。
- 模拟器实测封面换组、演示相册、日期信息和回顾页面。实体相机、其他系统版本和复杂权限组合尚未全面验收。

## 1.3.0 连续看图与双图对比 · 2026 年 12 月 17 日

- 离线执行 `gradlew.bat --offline :app:assembleDebug :app:assembleDebugAndroidTest :app:testDebugUnitTest :app:lintDebug` 成功。1 项单测通过。Lint 为 0 错误、50 警告，含兼容属性、文案、资源和依赖提示。apksigner v2 校验通过。
- 在独立的 Android 15（API 35）只读模拟器上安装两个 APK，完整 AndroidJUnitRunner 结果为 `OK (14 tests)`，用时 66.197 秒。图库测试创建 70 张临时测试图、每五张换一个日期。在筛选结果从第 1 张跳到第 65 张，返回后验证目标照片已在屏幕内。
- 从第一张滑到第二张再点珍藏，确认只有第二张被选中。检查多图分享 Intent 的 URI 数量、content 协议和临时只读授权。没有向外部应用发送照片。
- 对比页双击 A 后检查两张均为 2.5 倍。切为独立模式后只还原 A，再复位两张。分别设置不同倍率，转横屏重建 Activity 后验证 A 和 B 的倍率。手动检查图库缩略图定位、两张选片、竖屏上下对照、横屏左右对照和携带双图进入故事标题界面。
- 本轮未使用实体手机，未验收全部厂商相册、超大图库内存峰值和不同分享接收方的行为。图库只缓存当前查询的有序 ID 列表，按需加载原始记录和图像。打开期间增删的照片会在返回图库重新查询后反映。

## 1.4.0 照片、视频、日历与统计 · 2026 年 12 月 17 日

- 使用 JBR 25、Gradle 9.5.0 离线构建了应用和设备测试 APK。调试签名通过 apksigner v2 校验。1 项本地单测通过。Lint 0 错误、61 警告，包含依赖、兼容属性、文案与绘制问题。
- 独立 Android 15（API 35）只读模拟器覆盖安装 1.4.0。完整 AndroidJUnitRunner 结果为 `OK (17 tests)`，用时 86.349 秒。
- 通过临时系统照片验证上滑、撤销、退出复核与取消回收，通过私有测试照片验证图库大图上滑仅移出本次浏览及点击恢复。原有测试仍验证确认系统回收时只处理选中项。
- 在独立测试库验证 V1 升级至 V3、闰日、跨月、同时间照片排序、筛选月份、不可见照片、珍藏保护、待清理数量和字节数、视频与照片各自的已浏览数量。扫描本套件创建的临时 MediaStore 视频，验证不会进入相片索引，珍藏后不能标记，撤销待清理后重新可见。
- 视频测试实际运行内置 AVC 文件，检查播放器进度推进、轻触暂停、暂停时拖动、竖向翻页及切换 Tab 后回到上次视频。第一次联调发现关闭 Activity 时缩略图回收异常，改为在 Fragment 生命周期内复用 Glide RequestManager 后复测通过。
- 尚未验证实体机、其他 Android 版本、部分厂商视频编码、所有部分授权组合及真实视频系统回收确认。演示视频无声，不能代替实际音频设备验收。

## 1.5.0 行程与旅行作品 · 2026 年 12 月 17 日

- 新增 SQLiteOpenHelper V4 行程表、EXIF GPS 地点索引、照片时间与距离整理、手动日期行程、游记、Canvas 经纬路线图、主动开启的前台定位服务、行程桌面组件，以及明信片和旅行海报导出。
- `:app:assembleDebug` 离线构建成功。该轮没有启动模拟器，也没有录制或制作操作演示。
- 真机位置精度、Android 厂商前台服务限制、不同相机 EXIF GPS 格式和桌面启动器布局尚未设备验收。照片地点扫描与实时路线均需用户授权；路线只在应用前台主动开启服务后记录。

## 1.6.0 杂志、精选项目与 MemoFrame 名称 · 2026 年 12 月 17 日

- 新增杂志册相册/日期筛选、九张上限、封面/内文/双图跨幅、逐页文本编辑、左右翻页、朋友圈 JPEG 长图与多页 PDF。新增精选项目卡片、左侧月份筛选和右侧记忆流。V6 加入共享空间成员、邀请状态与角色模型；V7 加入需人工确认的位置推算。
- Gradle 离线强制重跑 `:app:assembleDebug` 成功。APK 包名 `com.memoframe.app`，版本 `1.6.0`，启动器标签为 `MemoFrame`。
- 模拟器 `emulator-5570` 原来安装的是 1.0.1（versionCode 2）。通过 `adb install -r` 覆盖更新到 1.6.0（versionCode 8），保留已安装包数据。
- 本轮未启动应用或执行设备测试。因此 1.0.1 数据库升级到 V7、页面实际排版、系统分享接收端、EXIF 推算质量及定位服务仍需设备验收。屏幕录像未生成。

## 1.7.0 个人中心、回顾信息与扩展样片 · 2026 年 12 月 17 日

- 使用 `gradlew.bat --offline --rerun-tasks :app:assembleDebug` 强制重新编译，结果 `BUILD SUCCESSFUL`。Java 编译保留一条既有 `TripTrackingService` deprecated API 提示。未运行单元测试、设备测试、Lint 或模拟器 UI 验收。
- APK 元数据确认包名 `com.memoframe.app`、版本 `1.7.0`、versionCode `9`、启动器名称 `MemoFrame`；调试 APK 约 21.3 MB。
- 新增个人中心及 9 张样片导入、回顾页的相对时间/地点和可拖面板、主 Tab 动效。样例地点是本地虚构坐标。
- 通过 ADB 将 APK 覆盖安装至 `emulator-5570`，命令成功。`dumpsys package` 确认设备版本 `versionCode=9`、`versionName=1.7.0`；应用未启动。
- 不同屏幕尺寸上的布局、信息手柄触感、位置建议和导出流程仍待交互验收。未录屏，未生成新的模拟器截图。

## 1.8.0 海报作品集、地图相册与视频交互 · 2026 年 12 月 17 日

- 首次增量构建在 `:app:mergeDebugAssets` 因 `app/src/main/assets` 和 `docs/db` 同名 SQL 失败。中间尝试显式子目录时，APK 检查发现 demo/license 路径被压平；改为 `stageMemoAssets` 从 `docs/db` 暂存 SQL，并保留 app assets 原目录结构。
- 最终执行 `:app:assembleDebug --rerun-tasks`，`compileDebugJavaWithJavac` 确认重新执行，资源合并、DEX 与 APK 打包全部成功。用 `aapt list` 确认 `assets/demo/field.jpg`、`assets/licenses/NOTICE.txt`、`assets/schema_v1.sql` 和 `assets/upgrade_v8.sql` 路径正确。Gradle 仍提示既有 API 弃用警告。
- 本轮未运行单元测试、instrumentation 测试、Lint 或录屏；没有模拟器布局与手势验收。地图相册当前是 Canvas 经纬度位置图，没有街道瓦片底图，Geocoder 搜索取决于系统服务。
- 新增 V8 数据迁移：海报布局与风格字段、作品分类和分类关联。当前仅确认构建整合，不将迁移设备执行结果标记为已验收。
- `aapt dump badging` 确认 APK 包名 `com.memoframe.app`、`1.8.0 / versionCode 10`、启动器名称 `MemoFrame`；APK 约 20.4 MiB。
- 本机没有配置 `adb` 到 PATH。使用项目预览脚本启动 `Medium_Phone` 时，5037 ADB daemon 无法启动；隔离到 5039 后 daemon 仍无法读取服务端握手，且没有检测到运行中的 Emulator 进程。已停止等待，未覆盖安装或启动应用。
- 预览失败不影响 APK 构建；现有模拟器安装版本尚未确认，启动预览后应再核实 `dumpsys package com.memoframe.app` 的版本字段。

## 1.9.0 本地通知、相簿整理与体验优化 · 2026 年 12 月 18 日

- 已实现「回到那天」的邻近日卡片流、卡内横向照片浏览、照片上滑整理与撤销；相似照片按 A/B 两条横向照片带展示，上滑进入待清理，支持撤销和并排比较。
- 后续源码自查补充了 Timeline 年/月份、100 条上限的本机通知收件箱和分类偏好、多相簿只看/排除、共享扫描互斥与 60 秒节流、照片 Glide 缓存恢复，以及记忆/创作/图库入口减拥挤。年份聚合、通知权限边界和相簿删除确认已做静态代码核对。
- `git diff --check` 通过；本轮没有运行单元测试、仪器测试、Lint、模拟器或录屏。
- APK 构建未完成：`gradlew.bat` 因用户目录 Gradle wrapper 锁文件不可写退出；使用工作区 Gradle 缓存后，离线找不到 AGP `9.3.3`；直接 Gradle 启动还遇到 `native-platform.dll` 加载失败。因此 1.9.0 尚未构建，也未安装到模拟器。
- 新增扫描协调与相簿多选在此环境下尚未编译验证；项目当前安装到模拟器的版本无法由本轮确认。登录、非 MediaStore 文件夹浏览和共享空间在线通知继续列为后续能力，不计为本机课程版已完成项。
