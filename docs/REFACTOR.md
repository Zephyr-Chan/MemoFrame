# 拾忆工程整理与验证清单

答辩可以先看 [五分钟演示路线与源码定位](DEFENSE.md)。本页记录本次整理的实际范围。对照基线取自任务开始时的工作区，包含当时未提交的改动。单看 Git 与上次提交的差异，还会看到项目此前的功能迭代。

## 目录和模块边界

| 路径 | 主要责任 | 修改时从哪里开始 |
|---|---|---|
| [app/src/main](../app/src/main) | Android 应用、组件注册、资源和运行素材 | 改组件查 AndroidManifest，改布局查 res/layout，地图轮廓、样片、模型和许可在 assets |
| [ui](../app/src/main/java/com/memoframe/app/ui) | 页面、手势、导航和 View | 五个主页面由 MainActivity 切换，工具页共用 ToolActivity。控件与 SQL 分开，变更筛选条件先定位相应业务查询 |
| [data](../app/src/main/java/com/memoframe/app/data) | 组装全局依赖、打开和升级数据库、凭据封装 | Stores、MemoryDb、KeystoreText |
| [media](../app/src/main/java/com/memoframe/app/media) | 索引、授权、照片和视频查询、指纹、地点、整理、媒体发布 | MediaIndex 决定何时读，MediaLibrary 和 VideoStore 决定读哪些素材，MediaOutput 处理新作品写入 |
| [revisit](../app/src/main/java/com/memoframe/app/revisit) | 抽组、日期范围、历史、回访与每日提醒 | ReviewLibrary、ReviewRange、ActivityHistory、RevisitStore、DailyMemoryWorker |
| [memory](../app/src/main/java/com/memoframe/app/memory) 与 [trip](../app/src/main/java/com/memoframe/app/trip) | 事件和文件夹、足迹索引、手动行程、路线服务 | MemoryStore、MemoryCollectionStore、PlaceIndexer、TripStore、TripTrackingService |
| [story](../app/src/main/java/com/memoframe/app/story) 与 [magazine](../app/src/main/java/com/memoframe/app/magazine) | 草稿、渲染、分页和导出 | StoryStore、StoryRenderer、MagazineStore、MagazineRenderer 共用排版和发布代码 |
| [ai](../app/src/main/java/com/memoframe/app/ai) | 本地识别及用户主动开启的视觉分析 | LocalVision、ModelScopeClient、ModelScopeSettings |
| [social](../app/src/main/java/com/memoframe/app/social) 与 [server](../server) | 本机动态、远程请求、独立社群服务 | SocialStore 读本机库，CommunityClient 对接 community.py，服务端负责在线身份与权限 |
| [docs/db](db) 与 [docs/tools](tools) | 数据库脚本、课程验证和素材工具 | stageMemoAssets 将脚本打入 APK。新增版本需同步 MemoryDb 和升级测试 |
| [单元测试](../app/src/test) 与 [设备测试](../app/src/androidTest) | 规则、存储、系统集成及 UI 测试 | 答辩导航第 7 节列出每项改动的测试，最后一节提供复现命令 |

## 文件、类和方法变化

| 旧位置或名称 | 现在的位置或名称 | 调整内容 |
|---|---|---|
| Stores.refreshMediaIndexIfNeeded、refreshVideoIndexIfNeeded 和 MediaGeneration | [MediaIndex](../app/src/main/java/com/memoframe/app/media/MediaIndex.java) 的 photos、videos、decide、signature | 一个地方管理刷新条件、两把锁、取消信号与进度。invalidate 和 albumsChanged 集中使缓存失效 |
| ui/SocialUi、MainActivity 的边距计算 | [ui/PhotoViews](../app/src/main/java/com/memoframe/app/ui/PhotoViews.java) | inset、dp 共用系统边距和单位换算。paper → roundedBackground，interaction → addAction，time → formatPostTime，image → thumbnail。fullImage 保留完整比例 |
| ui/StudioOutput 和故事、旅行、杂志各自的发布代码 | [media/MediaOutput](../app/src/main/java/com/memoframe/app/media/MediaOutput.java) | image 和 publish 统一申请与清理。故事、旅行、杂志原有目录、质量、文件格式仍由调用端指定 |
| 海报、故事、杂志重复的 Canvas 计算 | [story/PageDrawing](../app/src/main/java/com/memoframe/app/story/PageDrawing.java) | text 管理段落排版，centerCrop 处理等比居中裁剪 |
| DiscoverFragment.begin、draw 和多组布尔参数 | [DiscoverFragment](../app/src/main/java/com/memoframe/app/ui/DiscoverFragment.java) 的 startReview、renderPreview、refresh | 触发来源由 Refresh 枚举表示。开始、数量、换组、图库入口依次使用 startButton、batchButton、shuffleButton、galleryButton，数量用 batchSize |
| 时间线 updateModeButtons、图库单独的搜索工厂、回顾 around 和 recent | CalendarActivity.updateModeLabel、LibraryFragment.onViewCreated、ReviewLibrary.nearbyDays | 保留顶部年月切换、实际搜索框和按日邻近浏览。移除无调用的旧方法及隐藏控件 |
| 多处重复后台回调和错误提示 | [ScreenTasks](../app/src/main/java/com/memoframe/app/ui/ScreenTasks.java) 的 run 和 errorMessage | Activity 与 Fragment 在结果返回时分别判断宿主和原视图。页面保留独有的进度、取消与错误呈现 |
| ReviewLibrary 构造器及提醒、回顾各自的可见性查询 | MediaLibrary.reviewSource、ReviewLibrary.eligible、Recalls.eligible | 构造器只接收数据库与媒体库。提醒额外验证文件可读，回顾在 SQL 里按本地日期筛选 |
| 两套本地凭据读写、两处上传图片压缩 | [KeystoreText](../app/src/main/java/com/memoframe/app/data/KeystoreText.java) 与 CommunityClient.encodePhotos | 保持旧密钥别名和密文格式。发帖与共同相册共用缩图编码 |
| community.py 里的集中分发 | [route](../server/community.py#L591)、authenticate、account_request、friend_request、post_request、notification_request、album_request | 接口与事务边界保留。相册和发帖共用图片校验，关系解除后统一处理成员资格。部署仍可直接启动单个服务文件 |

## 删除清单

以下按本次开始时的文件名记录。核对时覆盖页面入口、资源引用、清单注册、数据库迁移和回归用例。课程材料里的旧名称可能出现在历史版本说明中。

- **3 个停用实现**　移除 ui/DayStrip.java、ui/PhotoMosaic.java、memory/SharedSpacePolicy.java。日期浏览、回忆排版、在线共同相册分别由 DayStackActivity、PhotoTimeline 和服务端 album_request 负责。
- **3 个已合并的旧文件名**　media/MediaGeneration.java、ui/SocialUi.java、ui/StudioOutput.java 的职责和去向见上表。
- **重复脚本**　移除 app/src/main/assets 的 schema_v1.sql 和 upgrade_v2.sql 至 upgrade_v8.sql 共 8 个副本。保留 docs/db 全部历史迁移。脚本打包由 [app/build.gradle](../app/build.gradle) 执行。
- **11 个无引用的 XML**　color/nav_glow.xml，layout/dialog_day.xml 和 view_action.xml，以及 drawable 下的 create_feature、hero_gradient、hero_shape、home_forest、ic_search、ic_shuffle、nav_focus、nav_glass 八个 XML。资源表另清理未使用的字符串、颜色、布局 ID 和样式。
- **临时文件与历史产物**　清除根 build 里的 course-1.1.0 至 course-1.4.0 旧交付包、试录视频、临时截图、预览与模拟器日志、旧 APK、ZIP 快照、测试 SQLite、地图中间数据、比较用工程和截图。清除 app/build 中的中间编译产物、旧测试报告和测试安装包。保留本次调试安装包及对应的输出元数据。
- **缓存**　清理项目 Gradle 9.5.0 转换与工作缓存、旧守护进程日志、构建清理记录、临时文件、IDE 的 caches 子目录及 server/__pycache__。按清理时的文件长度合计，第一轮批量清理含 13,846 个文件，约 1,199 MiB。清理后再次执行离线 assembleDebug，36 个构建任务全部重新运行成功。解包检查 14 份 SQL 文件与 docs/db 逐字节一致。Gradle 已重新生成本次编译所需的工作目录。
- **保留项**　全部已有 Markdown、文档插图和研究记录、第三方参考资料 Toolkit、预览脚本、Gradle Wrapper、离线依赖仓库、IDE 项目配置、本机签名文件与 server/community.sqlite3 业务库均保留。Toolkit 仅作参照，settings.gradle 只加载 app。
- **校验和兼容**　移除已被公共方法覆盖的判空、旧控件状态同步、废弃权限策略和重复导出分支。项目没有独立的运行审计子系统。继续在读图前检查权限，在登录和共同相册请求时校验身份与角色，在导出和数据库操作失败时回滚。静态检查依旧可以暴露兼容性问题。

第二轮清理重编临时日志、模拟器联调用库、工作区旧调试包及再生缓存，共 9,507 个文件、约 583 MiB。两轮共清除 23,353 个文件，累计文件大小约 1.74 GiB，包含两次生成的中间产物。APK 使用 [app/build.gradle](../app/build.gradle) 的原有输出路径，重新构建可以覆盖生成。保留本地依赖文件以支持离线重新编译。

## 验证结果

| 项目 | 结果 | 已核对的行为 |
|---|---|---|
| Debug 和测试包、JVM 测试、Android Lint | [Debug APK](../app/build/outputs/apk/debug/app-debug.apk) 构建成功，20 项单测通过，Lint 0 错误、252 警告 | 照片和视频索引、日期范围、城市归一化、指纹质量、统计与可见性等。警告仍有文案国际化和弃用接口等项 |
| Android 15 模拟器，API 35 | 36 项设备测试全部通过 | 旧库升级与外键、图库返回、时间筛选、往年回顾查询、回访、系统回收确认与撤销、比较缩放、手动行程、地名、视频、动态照片转 GIF、年度手账、1000 张素材检索和本地识别 |
| 失败与边界用例 | 两项新增设备测试均计入以上 36 项 | 跨月首尾时刻入选、范围外排除，写入失败和取消后查找包含待发布文件的集合，确认本次条目数为零 |
| 独立社群服务及数据库 | Python 服务用例 2 项、迁移验证 9 项通过 | 使用独立临时数据库验证账户、好友可见性、相册权限。设备用例还通过本机 8766 测试服务完整上传、下载、逐字节验证和移除样片 |
| 同机视觉对照 | 重构基线和最终工作区各取 10 张截图 | 除顶部 100 像素外，欢迎、个人中心、日历、统计、足迹地图无像素差异。回顾、社群、图库、记忆、创作对照缩略图人工核对布局，封面抽取、图片加载和动态区域存在像素差异 |

**范围**　模拟器使用内置样片和测试数据。实机相册供应商、厂商动态照片兼容、真实 GPS 路线、远程模型与正式公网服务仍需在对应环境验收。旧课程演示和历史截图见 [课程设计说明](COURSE_DESIGN.md)，当前操作以 [答辩导航](DEFENSE.md) 为准。
