# 拾忆 MemoFrame 课堂答辩与源码导航

[本轮社群、服务与排版演示](#studio-demo) · [第一次连接服务](社群上手.md)

对应 1.22.0 重构后的工作区 · Java 17 · Android 原生 View / XML · SQLite v14

**一句话介绍**　拾忆把手机里的照片和视频整理成可回顾、可创作、可分享的记忆。设备本地负责相册、时间线、足迹和作品，登录后可以使用独立的在线社群，用户也可以主动请求云端读图。

**课堂顺序**　[启动与导航](#startup) · [回顾和图库](#review) · [手动行程](#places) · [影像创作](#studio) · [社群权限](#social) · [改动对照](#changes) · [老师追问](#questions) · [测试复现](#tests)

**快速定位**　点击方法名打开源码。若本地预览器忽略 `#L` 行号，在 Android Studio 连按两次 Shift 搜类名，再用 Ctrl+F12 搜方法。涉及同名重载时，优先看参数最完整的实现。页面布局找不到时，查 `onCreate`、`onViewCreated`、`content(...)` 和 `onDraw`，有些视图在 Java 中构建。

**如果只讲三个实现**　先讲 [回顾抽组](../app/src/main/java/com/memoframe/app/revisit/ReviewLibrary.java#L44)，再讲 [相似分组](../app/src/main/java/com/memoframe/app/media/SimilarPhotos.java#L105)，最后讲 [安全导出](../app/src/main/java/com/memoframe/app/media/MediaOutput.java#L25)。每次先在手机操作，再打开对应实现，最后给出一个边界用例。

## 1. 建议按这条路线演示

| 时间 | 手机上做什么 | 给老师看哪段实现 |
|---|---|---|
| 0–30 秒 | 游客进入，指出五个主入口 | [WelcomeActivity.enter](../app/src/main/java/com/memoframe/app/ui/WelcomeActivity.java#L23) 保存入口选择，[MainActivity.open](../app/src/main/java/com/memoframe/app/MainActivity.java#L51) 将底栏序号映射到 Fragment |
| 30–70 秒 | 回顾右上角人像，导入扩展样片，再到图库选两张对比 | [ProfileActivity.loadSamples](../app/src/main/java/com/memoframe/app/ui/ProfileActivity.java#L231) → [DemoMedia.loadExpanded](../app/src/main/java/com/memoframe/app/media/DemoMedia.java#L64) → [CompareActivity.bind](../app/src/main/java/com/memoframe/app/ui/CompareActivity.java#L90)。样片在应用目录，无需展示私人相册 |
| 70–110 秒 | 设日期和每组张数，左右翻页，打开「回到那天」 | [DiscoverFragment.refresh](../app/src/main/java/com/memoframe/app/ui/DiscoverFragment.java#L218) → [ReviewLibrary.group](../app/src/main/java/com/memoframe/app/revisit/ReviewLibrary.java#L44)。再打开 [ReviewLibrary.nearbyDays](../app/src/main/java/com/memoframe/app/revisit/ReviewLibrary.java#L106) 对照时间窗口 |
| 110–150 秒 | 展示相似建议和待清理。只演示复核与撤销 | [SimilarPhotos.group](../app/src/main/java/com/memoframe/app/media/SimilarPhotos.java#L105) 做候选分组，[MediaLibrary.cleanupBlock](../app/src/main/java/com/memoframe/app/media/MediaLibrary.java#L470) 检查受保护素材，[MediaActivity.requestTrash](../app/src/main/java/com/memoframe/app/ui/MediaActivity.java#L402) 交给系统 |
| 150–210 秒 | 从「记忆」建文件夹，选片，再看足迹地图 | [MemoryCollectionStore.timeline](../app/src/main/java/com/memoframe/app/memory/MemoryCollectionStore.java#L51) 组织事件，[PlaceIndexer.scan](../app/src/main/java/com/memoframe/app/trip/PlaceIndexer.java#L34) 读照片位置，[WorldPhotoMapView.regroup](../app/src/main/java/com/memoframe/app/ui/WorldPhotoMapView.java#L101) 聚合标记 |
| 210–260 秒 | 创作 → 年度手账，替换一张，打开海报预览 | [YearJournalActivity.selectYear](../app/src/main/java/com/memoframe/app/ui/YearJournalActivity.java#L58) → [EditorialActivity.render](../app/src/main/java/com/memoframe/app/ui/EditorialActivity.java#L136) → [MediaOutput.publish](../app/src/main/java/com/memoframe/app/media/MediaOutput.java#L25) |
| 追问时 | 点社群展示示例，或演示离线选片 | [CommunityFragment.load](../app/src/main/java/com/memoframe/app/ui/CommunityFragment.java#L63) 与 [OnlineCommunityActivity.feed](../app/src/main/java/com/memoframe/app/ui/OnlineCommunityActivity.java#L113) 属于两个数据源。[PhotoAdviceActivity.analyze](../app/src/main/java/com/memoframe/app/ui/PhotoAdviceActivity.java#L47) 不调用云服务 |

<a id="startup"></a>

## 2. 从启动到数据落盘

[清单](../app/src/main/AndroidManifest.xml) 声明应用类、启动页、Activity、Service、组件和权限。[构建配置](../app/build.gradle) 定义 SDK、Java 版本、依赖以及资源打包。Android 客户端根目录为 [com.memoframe.app](../app/src/main/java/com/memoframe/app)。

| 层次 | 代码位置 | 如何配合 |
|---|---|---|
| 启动与会话 | [activity_welcome.xml](../app/src/main/res/layout/activity_welcome.xml) → [WelcomeActivity.onCreate](../app/src/main/java/com/memoframe/app/ui/WelcomeActivity.java#L30) → [WelcomeActivity.enter](../app/src/main/java/com/memoframe/app/ui/WelcomeActivity.java#L23) | 首次选择游客或在线登录。`entry_mode_chosen` 记录做过入口选择，不代表服务器已认证。游客可独立使用本地功能 |
| 主导航 | [activity_main.xml](../app/src/main/res/layout/activity_main.xml) → [MainActivity.open](../app/src/main/java/com/memoframe/app/MainActivity.java#L51) → [MainActivity.show](../app/src/main/java/com/memoframe/app/MainActivity.java#L76) | 序号 0–4 依次是回顾、社群、图库、记忆、创作。Fragment 状态保存后暂存切换请求，[MainActivity.onPostResume](../app/src/main/java/com/memoframe/app/MainActivity.java#L90) 再执行。[MainActivity.markSelected](../app/src/main/java/com/memoframe/app/MainActivity.java#L99) 更新选中态 |
| 应用级对象 | [MemoFrameApp.stores](../app/src/main/java/com/memoframe/app/MemoFrameApp.java#L14) → [Stores.get](../app/src/main/java/com/memoframe/app/data/Stores.java#L69) / [Stores.Stores](../app/src/main/java/com/memoframe/app/data/Stores.java#L73) | 页面取得同一个数据库和业务对象集合。`Stores` 负责组装依赖，`io` 为三线程执行器。业务 SQL 在对应模块，界面负责交互和渲染 |
| 二级工具页 | [activity_tool.xml](../app/src/main/res/layout/activity_tool.xml) → [ToolActivity.onCreate](../app/src/main/java/com/memoframe/app/ui/ToolActivity.java#L25) → [ToolActivity.action](../app/src/main/java/com/memoframe/app/ui/ToolActivity.java#L54) | 共用标题、返回、状态和内容区。各页注册菜单项，点击触发回调。[PhotoViews.inset](../app/src/main/java/com/memoframe/app/ui/PhotoViews.java#L21) 处理系统栏边距 |
| 后台结果 | [ScreenTasks.run](../app/src/main/java/com/memoframe/app/ui/ScreenTasks.java#L15) → [ScreenTasks.execute](../app/src/main/java/com/memoframe/app/ui/ScreenTasks.java#L29) → 成功或失败回调 | 先在后台读写，再投递主线程。Activity 退出或 Fragment 的原 View 被替换后，丢弃过期结果。快速切换筛选时，页面还会比对请求序号 |
| 持久化 | [MemoryDb.onConfigure](../app/src/main/java/com/memoframe/app/data/MemoryDb.java#L22) → [MemoryDb.onCreate](../app/src/main/java/com/memoframe/app/data/MemoryDb.java#L26) / [MemoryDb.onUpgrade](../app/src/main/java/com/memoframe/app/data/MemoryDb.java#L44) | `memory.db` 开启外键。新装先执行 v1，随后与旧库共用同一条逐版升级路径。轻量选项保存在 SharedPreferences，大图通过 URI 或私有文件路径引用 |

### 从表名反查业务

| 数据 | 建表或变更脚本 | 关系要点 |
|---|---|---|
| 照片、记忆、创作、回访 | [v1](db/schema_v1.sql) · [v2](db/upgrade_v2.sql) | `media_asset` 是照片主表。`event_asset` 关联事件，`creation_item` 关联创作项目。`media_fingerprint` 缓存指纹，`cleanup_queue` 保存待清理项 |
| 视频、地点、行程、杂志 | [v3](db/upgrade_v3.sql) · [v4](db/upgrade_v4.sql) · [v5](db/upgrade_v5.sql) | `video_asset` 单独管理视频。`photo_place` 保存照片地点，`trip_photo` 关联行程。杂志分为期、页和页内照片 |
| 主题和作品分类 | [v6](db/upgrade_v6.sql) · [v7](db/upgrade_v7.sql) · [v8](db/upgrade_v8.sql) | `collection_event` 连接文件夹与事件。`photo_place_suggestion` 保存待确认地点。`portfolio_assignment` 记录作品归类 |
| 社群与统计 | [v9](db/upgrade_v9.sql) · [v10](db/upgrade_v10.sql) · [v11](db/upgrade_v11.sql) | `social_*` 属于本机社群。`review_activity` 以本地日期、媒体类型、素材 ID 为联合主键 |
| 筛选、分析与旅行 | [v12](db/upgrade_v12.sql) · [v13](db/upgrade_v13.sql) · [v14](db/upgrade_v14.sql) | `album_exclusion` 记录排除项，`ai_photo_analysis` 缓存云端分析，`photo_gps_scan` 保存扫描进度，`trip_stop` 保存手动站点 |

<a id="review"></a>

## 3. 相册、回顾和整理

### 图库如何显示手机里的照片

| 入口 | 实现与调用关系 |
|---|---|
| 回顾 → 筛选 | [AlbumFilterActivity.onCreate](../app/src/main/java/com/memoframe/app/ui/AlbumFilterActivity.java#L17) → [AlbumRules.discover](../app/src/main/java/com/memoframe/app/media/AlbumRules.java#L22) 列出可访问目录。保存后 [AlbumRules.save](../app/src/main/java/com/memoframe/app/media/AlbumRules.java#L44) 写入排除记录，[MediaIndex.albumsChanged](../app/src/main/java/com/memoframe/app/media/MediaIndex.java#L39) 使照片和视频下次重新检查。默认仅能读取系统授权范围 |
| 自动检索 | [PhotoAccess.scope](../app/src/main/java/com/memoframe/app/media/PhotoAccess.java#L21) 区分完整、部分和无授权。[MediaIndex.photos](../app/src/main/java/com/memoframe/app/media/MediaIndex.java#L51) / [MediaIndex.videos](../app/src/main/java/com/memoframe/app/media/MediaIndex.java#L62) 分开加锁，[MediaIndex.decide](../app/src/main/java/com/memoframe/app/media/MediaIndex.java#L76) 结合媒体库变化、权限、规则版本和 60 秒窗口决定跳过、检查选择器或扫描。[MediaWatch](../app/src/main/java/com/memoframe/app/ui/MediaWatch.java) 合并连续的系统变化通知 |
| 系统相册和单独导入 | [MediaLibrary.scan](../app/src/main/java/com/memoframe/app/media/MediaLibrary.java#L70) 按存储卷查询 MediaStore，以 URI 去重，每 200 条交给 [MediaLibrary.saveBatch](../app/src/main/java/com/memoframe/app/media/MediaLibrary.java#L113)。[MediaLibrary.hideUnseen](../app/src/main/java/com/memoframe/app/media/MediaLibrary.java#L131) 处理消失的条目。系统选择器走 [MediaLibrary.importPicked](../app/src/main/java/com/memoframe/app/media/MediaLibrary.java#L145)，演示素材走 [DemoMedia.load](../app/src/main/java/com/memoframe/app/media/DemoMedia.java#L59) |
| 图库 → 搜索、相簿、日期 | [fragment_library.xml](../app/src/main/res/layout/fragment_library.xml) → [LibraryFragment.onViewCreated](../app/src/main/java/com/memoframe/app/ui/LibraryFragment.java#L102) → [LibraryFragment.load](../app/src/main/java/com/memoframe/app/ui/LibraryFragment.java#L256) → [MediaLibrary.page](../app/src/main/java/com/memoframe/app/media/MediaLibrary.java#L210) / [MediaLibrary.filters](../app/src/main/java/com/memoframe/app/media/MediaLibrary.java#L228)。常规分页 60 张，[LibraryGrid](../app/src/main/java/com/memoframe/app/ui/LibraryGrid.java) 组织日期和照片行，[SmartAlbum.save](../app/src/main/java/com/memoframe/app/media/SmartAlbum.java#L11) 保存条件 |
| 大图、多选和对比 | [LibraryFragment.openPhoto](../app/src/main/java/com/memoframe/app/ui/LibraryFragment.java#L459) → [GalleryActivity.select](../app/src/main/java/com/memoframe/app/ui/GalleryActivity.java#L166)。[InspectPhoto.onTouchEvent](../app/src/main/java/com/memoframe/app/ui/InspectPhoto.java#L60) 处理缩放平移，[CompareActivity.bind](../app/src/main/java/com/memoframe/app/ui/CompareActivity.java#L90) 绑定 A/B 图。系统分享走 [PhotoShare.request](../app/src/main/java/com/memoframe/app/ui/PhotoShare.java#L17) |

### 三个容易混淆的日期入口

| 用户要做什么 | 怎么做 | 对应实现 |
|---|---|---|
| 从指定日期抽取一组 | 回顾 → 时间范围、每组张数 → 开始 | [DiscoverFragment.chooseRange](../app/src/main/java/com/memoframe/app/ui/DiscoverFragment.java#L155) → [DateRangeDialog.show](../app/src/main/java/com/memoframe/app/ui/DateRangeDialog.java#L18) → [DiscoverFragment.setRange](../app/src/main/java/com/memoframe/app/ui/DiscoverFragment.java#L176)。另由 [DiscoverFragment.chooseBatch](../app/src/main/java/com/memoframe/app/ui/DiscoverFragment.java#L195) 保存 1–100 张。[ReviewRange.untilMillis](../app/src/main/java/com/memoframe/app/revisit/ReviewRange.java#L18) 用结束日次日零点作为排他上限 |
| 看历年同月同日 | 回顾 → 往年今日 → 选年份 | [DiscoverFragment.anniversary](../app/src/main/java/com/memoframe/app/ui/DiscoverFragment.java#L182) → [ReviewLibrary.anniversaries](../app/src/main/java/com/memoframe/app/revisit/ReviewLibrary.java#L74) 按年月日分组，排除今天及未来，传具体日期给 [RecallActivity.load](../app/src/main/java/com/memoframe/app/ui/RecallActivity.java#L144) |
| 看当前照片附近的几天 | 在回顾中捏合或点「回到那天」 | [RecallActivity.day](../app/src/main/java/com/memoframe/app/ui/RecallActivity.java#L478) → [ReviewLibrary.nearbyDays](../app/src/main/java/com/memoframe/app/revisit/ReviewLibrary.java#L106) → [DayStackActivity.showDays](../app/src/main/java/com/memoframe/app/ui/DayStackActivity.java#L115)。以拍摄日为中心取前后各 3 天，按时间和 ID 排序，横向浏览。长按需要确认，点开大图带 `safe_browse` 标志 |

- **照片与截图**　[fragment_discover.xml](../app/src/main/res/layout/fragment_discover.xml) → [ReviewHubFragment.show](../app/src/main/java/com/memoframe/app/ui/ReviewHubFragment.java#L14) / [DiscoverFragment.startReview](../app/src/main/java/com/memoframe/app/ui/DiscoverFragment.java#L328) → [activity_recall.xml](../app/src/main/res/layout/activity_recall.xml)。[ReviewLibrary.eligible](../app/src/main/java/com/memoframe/app/revisit/ReviewLibrary.java#L32) 应用可见性条件，[ReviewLibrary.group](../app/src/main/java/com/memoframe/app/revisit/ReviewLibrary.java#L44) 优先较早看过或未看过的内容，同等条件随机，换一组时直接打乱。[ReviewLibrary.restore](../app/src/main/java/com/memoframe/app/revisit/ReviewLibrary.java#L91) 依原 ID 顺序恢复。[ReviewPager.onBindViewHolder](../app/src/main/java/com/memoframe/app/ui/ReviewPager.java#L45) 绑定翻页和手势。
- **视频**　回顾选择视频 → [fragment_video.xml](../app/src/main/res/layout/fragment_video.xml) → [VideoFragment.load](../app/src/main/java/com/memoframe/app/ui/VideoFragment.java#L212)。首页和播放器共用 [VideoStore.feed](../app/src/main/java/com/memoframe/app/media/VideoStore.java#L135) 的时间窗口。[VideoFragment.choose](../app/src/main/java/com/memoframe/app/ui/VideoFragment.java#L190) 切换视频来源，`video_random` 控制是否打乱播放列表，[VideoPlayback](../app/src/main/java/com/memoframe/app/ui/VideoPlayback.java) 负责实际播放，[VideoFragment.scheduleAutoNext](../app/src/main/java/com/memoframe/app/ui/VideoFragment.java#L304) 处理完播续播。[VideoQueueActivity.show](../app/src/main/java/com/memoframe/app/ui/VideoQueueActivity.java#L49) 显示封面和多选，[VideoQueueActivity.requestTrash](../app/src/main/java/com/memoframe/app/ui/VideoQueueActivity.java#L104) 与 [VideoStore.confirm](../app/src/main/java/com/memoframe/app/media/VideoStore.java#L184) 处理系统回收。
- **照片清理**　[RecallActivity.remove](../app/src/main/java/com/memoframe/app/ui/RecallActivity.java#L393) 暂存本组操作，[RecallActivity.undo](../app/src/main/java/com/memoframe/app/ui/RecallActivity.java#L433) 可恢复。[RecallActivity.confirm](../app/src/main/java/com/memoframe/app/ui/RecallActivity.java#L458) 先让用户复核，[RecallActivity.submit](../app/src/main/java/com/memoframe/app/ui/RecallActivity.java#L469) → [MediaLibrary.stageReviewed](../app/src/main/java/com/memoframe/app/media/MediaLibrary.java#L451) 写队列。可从 [MediaActivity.trash](../app/src/main/java/com/memoframe/app/ui/MediaActivity.java#L371) 再次勾选。[MediaActivity.requestTrash](../app/src/main/java/com/memoframe/app/ui/MediaActivity.java#L402) 调用 [MediaLibrary.eligibleTrash](../app/src/main/java/com/memoframe/app/media/MediaLibrary.java#L485) 筛选并请求 Android 确认，[MediaLibrary.verifyTrash](../app/src/main/java/com/memoframe/app/media/MediaLibrary.java#L497) 回查实际状态。珍藏、引用和来源限制见 [MediaLibrary.cleanupBlock](../app/src/main/java/com/memoframe/app/media/MediaLibrary.java#L470)。图库多选入口在 [LibraryFragment.queueSelected](../app/src/main/java/com/memoframe/app/ui/LibraryFragment.java#L580)。
- **相似与重复**　[MediaActivity.analyze](../app/src/main/java/com/memoframe/app/ui/MediaActivity.java#L122) → [SimilarPhotos.analyze](../app/src/main/java/com/memoframe/app/media/SimilarPhotos.java#L32) 每批最多 500 张。[SimilarPhotos.fingerprint](../app/src/main/java/com/memoframe/app/media/SimilarPhotos.java#L58) 按文件修改时间、大小和算法版本复用缓存。大小相同时尝试计算 SHA-256，摘要相同可跨日期匹配。近似图使用 9×8 灰度采样生成 64 位 dHash，[SimilarPhotos.bucket](../app/src/main/java/com/memoframe/app/media/SimilarPhotos.java#L140) 分成 9 段，[SimilarPhotos.group](../app/src/main/java/com/memoframe/app/media/SimilarPhotos.java#L105) 只需复核共享某个分段的候选。与分组时选出的基准照片相隔不超过 72 小时且汉明距离不超过 8 时可归组。珍藏优先，其次参考 [DHash.quality](../app/src/main/java/com/memoframe/app/media/DHash.java#L25)，最终由用户选择。
- **日历和统计**　[activity_month.xml](../app/src/main/res/layout/activity_month.xml) → [CalendarActivity.shiftDate](../app/src/main/java/com/memoframe/app/ui/CalendarActivity.java#L174) / [CalendarActivity.setMode](../app/src/main/java/com/memoframe/app/ui/CalendarActivity.java#L123) → [Organizer.periods](../app/src/main/java/com/memoframe/app/media/Organizer.java#L72)。月视图按日、年视图按月计数并取最新封面。[ReviewLibrary.seen](../app/src/main/java/com/memoframe/app/revisit/ReviewLibrary.java#L111)、[VideoStore.seen](../app/src/main/java/com/memoframe/app/media/VideoStore.java#L166) → [ActivityHistory.record](../app/src/main/java/com/memoframe/app/revisit/ActivityHistory.java#L14) → [ActivityHistory.year](../app/src/main/java/com/memoframe/app/revisit/ActivityHistory.java#L19) → [StatsActivity.history](../app/src/main/java/com/memoframe/app/ui/StatsActivity.java#L52) → [ContributionView.onDraw](../app/src/main/java/com/memoframe/app/ui/ContributionView.java#L31)。同一天重复查看同一素材只记一次，照片与视频 ID 即使相同也分开计数。旧版只能回填已知的最后查看日。

<a id="places"></a>

## 4. 记忆、回访和地图

| 手机入口 | 代码与数据流 |
|---|---|
| 记忆 → 左上角文件夹 | [fragment_page.xml](../app/src/main/res/layout/fragment_page.xml) → [MemoryFragment.chooseFolder](../app/src/main/java/com/memoframe/app/ui/MemoryFragment.java#L133) / [MemoryFragment.createFolder](../app/src/main/java/com/memoframe/app/ui/MemoryFragment.java#L152) → [MemoryFragment.refresh](../app/src/main/java/com/memoframe/app/ui/MemoryFragment.java#L91)。[CollectionActivity.addMemory](../app/src/main/java/com/memoframe/app/ui/CollectionActivity.java#L174) 关联已选事件，[MemoryCollectionStore.timeline](../app/src/main/java/com/memoframe/app/memory/MemoryCollectionStore.java#L51) 读时间线，[PhotoTimeline](../app/src/main/java/com/memoframe/app/ui/PhotoTimeline.java) 绘制卡片。一个主题可跨地点、跨年份 |
| 选择照片、候选记忆、事件详情 | [MemoryActivity.newEvent](../app/src/main/java/com/memoframe/app/ui/MemoryActivity.java#L71) → [MemoryStore.create](../app/src/main/java/com/memoframe/app/memory/MemoryStore.java#L114) → [AssetStore.prepare](../app/src/main/java/com/memoframe/app/media/AssetStore.java#L24)。[EventCandidates.group](../app/src/main/java/com/memoframe/app/memory/EventCandidates.java#L12) 提供时间分组候选。[MemoryActivity.manage](../app/src/main/java/com/memoframe/app/ui/MemoryActivity.java#L150) → [MemoryStore.update](../app/src/main/java/com/memoframe/app/memory/MemoryStore.java#L135)、[MemoryStore.merge](../app/src/main/java/com/memoframe/app/memory/MemoryStore.java#L179)、[MemoryStore.split](../app/src/main/java/com/memoframe/app/memory/MemoryStore.java#L198) 修改事件或关联 |
| 事件详情 → 时光回访 | [view_revisit_camera.xml](../app/src/main/res/layout/view_revisit_camera.xml) → [RevisitActivity.bindCamera](../app/src/main/java/com/memoframe/app/ui/RevisitActivity.java#L116) → [RevisitActivity.takePhoto](../app/src/main/java/com/memoframe/app/ui/RevisitActivity.java#L140)。CameraX 拍照，[AlignmentView.onDraw](../app/src/main/java/com/memoframe/app/ui/AlignmentView.java#L47) 做透明度与对齐预览，[RevisitStore.save](../app/src/main/java/com/memoframe/app/revisit/RevisitStore.java#L47) 保存新旧照片关系和对齐参数 |
| 记忆 → 足迹地图 | [TripActivity.list](../app/src/main/java/com/memoframe/app/ui/TripActivity.java#L102) → [TripActivity.indexPlaces](../app/src/main/java/com/memoframe/app/ui/TripActivity.java#L236) → [PlaceIndexer.scan](../app/src/main/java/com/memoframe/app/trip/PlaceIndexer.java#L34)。读取原图 GPS 须有相应授权，按照片保存扫描结果以便续扫。[PhotoPlaceStore.album](../app/src/main/java/com/memoframe/app/media/PhotoPlaceStore.java#L20) 将已定位与缺定位的照片分开。[PlaceIndexer.suggestNearby](../app/src/main/java/com/memoframe/app/trip/PlaceIndexer.java#L90) 生成候选，经 [PlaceSuggestionActivity.decide](../app/src/main/java/com/memoframe/app/ui/PlaceSuggestionActivity.java#L51) 复核 |
| 地名、城市与封面 | [PhotoPlaceStore.label](../app/src/main/java/com/memoframe/app/media/PhotoPlaceStore.java#L39) 优先采用照片地点，再查旧行程关联。[PlaceNames.resolve](../app/src/main/java/com/memoframe/app/media/PlaceNames.java#L43) 处理地点名称，[CityIdentity.key](../app/src/main/java/com/memoframe/app/media/CityIdentity.java#L18) 归一化城市。[FootprintSummary.compute](../app/src/main/java/com/memoframe/app/ui/FootprintSummary.java#L16) 做统计，[CityJournalActivity.show](../app/src/main/java/com/memoframe/app/ui/CityJournalActivity.java#L39) 展示城市手账。[MapCovers.choose](../app/src/main/java/com/memoframe/app/media/MapCovers.java#L11) 保存用户封面选择 |
| 地图显示和补录 | [OfflineCountries.load](../app/src/main/java/com/memoframe/app/media/OfflineCountries.java#L33) 共用离线国家轮廓，[OfflineCountries.at](../app/src/main/java/com/memoframe/app/media/OfflineCountries.java#L81) 查坐标归属。[WorldPhotoMapView.regroup](../app/src/main/java/com/memoframe/app/ui/WorldPhotoMapView.java#L101) 按当前尺度聚合，[WorldPhotoMapView.onDraw](../app/src/main/java/com/memoframe/app/ui/WorldPhotoMapView.java#L147) 绘制。[MapAlbumActivity.setLocation](../app/src/main/java/com/memoframe/app/ui/MapAlbumActivity.java#L145) → [PhotoPlaceStore.save](../app/src/main/java/com/memoframe/app/media/PhotoPlaceStore.java#L49) 更新本地位置记录，不改写照片 |
| 足迹地图 → 我的行程 | [TripStore.manual](../app/src/main/java/com/memoframe/app/trip/TripStore.java#L133) 只列手动或已导入行程。旧数据经 [TripStore.legacy](../app/src/main/java/com/memoframe/app/trip/TripStore.java#L134) → [TripStore.adopt](../app/src/main/java/com/memoframe/app/trip/TripStore.java#L135) 显式导入。[TripActivity.createManual](../app/src/main/java/com/memoframe/app/ui/TripActivity.java#L319) 新建，[TripActivity.stopForm](../app/src/main/java/com/memoframe/app/ui/TripActivity.java#L541) 管理站点，[TripActivity.addPhotos](../app/src/main/java/com/memoframe/app/ui/TripActivity.java#L556) 添加照片 |
| 行程详情 → 导入文字攻略、路线记录 | [TripStore.importGuide](../app/src/main/java/com/memoframe/app/trip/TripStore.java#L192) 按空行分天，行内可写「地点 + 竖线 + 攻略」，一次最多 150 站，整批在事务中提交。[TripActivity.toggleTracking](../app/src/main/java/com/memoframe/app/ui/TripActivity.java#L578) → [TripTrackingService.onLocationChanged](../app/src/main/java/com/memoframe/app/trip/TripTrackingService.java#L119) → [TripStore.recordPoint](../app/src/main/java/com/memoframe/app/trip/TripStore.java#L233)。[TripMapView.onDraw](../app/src/main/java/com/memoframe/app/ui/TripMapView.java#L35) 画本次路线 |

**答辩提示**　地图有照片、城市数较少和行程为空可以同时成立。经纬度能定位照片，城市统计还依赖可识别的城市名，手动行程需要用户主动创建或导入。原图没有 GPS 或只获得部分相册权限时，可展示手动补录。

<a id="studio"></a>

## 5. 创作、选片和导出

入口集中在 [fragment_create.xml](../app/src/main/res/layout/fragment_create.xml) 与 [CreateFragment.onViewCreated](../app/src/main/java/com/memoframe/app/ui/CreateFragment.java#L17)。看作品效果先找渲染方法，看保存结果再找写文件和记录归档的方法。

| 操作 | 实现位置及关键规则 |
|---|---|
| 年度手账、精选手账 | [MediaLibrary.journalPhotos](../app/src/main/java/com/memoframe/app/media/MediaLibrary.java#L58) → [YearJournalActivity.selectYear](../app/src/main/java/com/memoframe/app/ui/YearJournalActivity.java#L58) 每个有照片的月份选一张，依次优先用户指定、珍藏、当月首个候选。传 `selection` 时按指定顺序显示。[YearJournalActivity.play](../app/src/main/java/com/memoframe/app/ui/YearJournalActivity.java#L182) 控制轮播和唱片动画，[YearJournalActivity.write](../app/src/main/java/com/memoframe/app/ui/YearJournalActivity.java#L162) / [YearJournalActivity.replace](../app/src/main/java/com/memoframe/app/ui/YearJournalActivity.java#L171) 写文字或换照片 |
| 排成海报、精选海报 | [EditorialActivity.edit](../app/src/main/java/com/memoframe/app/ui/EditorialActivity.java#L87) → [EditorialActivity.render](../app/src/main/java/com/memoframe/app/ui/EditorialActivity.java#L136) → [EditorialActivity.save](../app/src/main/java/com/memoframe/app/ui/EditorialActivity.java#L114)。把选择的照片、标题、手记和排版参数画成一张图片 |
| 故事模板、草稿 | [CreateFragment.template](../app/src/main/java/com/memoframe/app/ui/CreateFragment.java#L34) → [view_story_editor.xml](../app/src/main/res/layout/view_story_editor.xml) → [StoryActivity.editor](../app/src/main/java/com/memoframe/app/ui/StoryActivity.java#L151)。[StoryActivity.save](../app/src/main/java/com/memoframe/app/ui/StoryActivity.java#L358) 调用 [StoryStore.save](../app/src/main/java/com/memoframe/app/story/StoryStore.java#L44) 保存顺序和裁剪参数，[StoryRenderer.render](../app/src/main/java/com/memoframe/app/story/StoryRenderer.java#L26) 按版式绘制。[StoryActivity.export](../app/src/main/java/com/memoframe/app/ui/StoryActivity.java#L400) 经 [ExportService](../app/src/main/java/com/memoframe/app/story/ExportService.java) 和 [StoryExport.save](../app/src/main/java/com/memoframe/app/story/StoryExport.java#L19) 导出 |
| 杂志册 | [MagazineActivity.selectRange](../app/src/main/java/com/memoframe/app/ui/MagazineActivity.java#L97) → [MagazineStore.create](../app/src/main/java/com/memoframe/app/magazine/MagazineStore.java#L31) → [MagazineActivity.reader](../app/src/main/java/com/memoframe/app/ui/MagazineActivity.java#L136)。[MagazineStore.editPage](../app/src/main/java/com/memoframe/app/magazine/MagazineStore.java#L157) 保存页内容，[MagazineRenderer.drawPage](../app/src/main/java/com/memoframe/app/magazine/MagazineRenderer.java#L83) 负责单页，[MagazineRenderer.writeLongImage](../app/src/main/java/com/memoframe/app/magazine/MagazineRenderer.java#L52) 与 [MagazineRenderer.writePdf](../app/src/main/java/com/memoframe/app/magazine/MagazineRenderer.java#L69) 分别组合长图和 PDF |
| 旅行作品、作品档案 | [TripArtworkActivity.render](../app/src/main/java/com/memoframe/app/ui/TripArtworkActivity.java#L44) → [TravelArtwork.save](../app/src/main/java/com/memoframe/app/story/TravelArtwork.java#L32)。[ArchiveActivity.showArchive](../app/src/main/java/com/memoframe/app/ui/ArchiveActivity.java#L110) 汇总已归档作品，[PortfolioStore.assign](../app/src/main/java/com/memoframe/app/story/PortfolioStore.java#L37) 保存分类。导出到系统相册和写入作品档案是两步，各模块独立决定是否归档 |
| 动态工坊 | [MotionStudioActivity.update](../app/src/main/java/com/memoframe/app/ui/MotionStudioActivity.java#L84) 以 0.1 秒调起点、时长和封面，最长 5 秒。[MotionStudioActivity.export](../app/src/main/java/com/memoframe/app/ui/MotionStudioActivity.java#L96) → [MotionClip.gif](../app/src/main/java/com/memoframe/app/ui/MotionClip.java#L72) / [MotionClip.motion](../app/src/main/java/com/memoframe/app/ui/MotionClip.java#L82)。[MotionClip.extract](../app/src/main/java/com/memoframe/app/ui/MotionClip.java#L40) 读取支持的内嵌片段，[LoopGif.frame](../app/src/main/java/com/memoframe/app/ui/LoopGif.java#L33) 写 GIF 帧。`.MP.jpg` 使用 JPEG、XMP 和 MP4，能否动态播放取决于相册支持，不保证兼容苹果 Live Photo |
| 影像分析与选片 | [PhotoAdviceActivity.autoLoad](../app/src/main/java/com/memoframe/app/ui/PhotoAdviceActivity.java#L40) → [MediaLibrary.adviceCandidates](../app/src/main/java/com/memoframe/app/media/MediaLibrary.java#L66) 最近最多 36 张 → [PhotoSignals.measure](../app/src/main/java/com/memoframe/app/media/PhotoSignals.java#L6) 本地清晰度、明暗等技术分 → 前 9 张用 [LocalVision.detect](../app/src/main/java/com/memoframe/app/ai/LocalVision.java#L24) 做 EfficientDet-Lite0 主体检测。分数供参考，夜景、剪影等需要人工判断 |
| 主动开启云端解读 | [PhotoAdviceActivity.cloudAnalyze](../app/src/main/java/com/memoframe/app/ui/PhotoAdviceActivity.java#L127) → [ModelScopeClient.analyzeResult](../app/src/main/java/com/memoframe/app/ai/ModelScopeClient.java#L110) → [ModelScopeClient.vision](../app/src/main/java/com/memoframe/app/ai/ModelScopeClient.java#L69)。每次最多取前 3 张，按照片 ID、修改时间、大小、模型、提示版本查缓存。未命中才逐张发最长边 1024 像素的重编码缩略图，未开启时全程本地。[PhotoAdviceActivity.createMagazine](../app/src/main/java/com/memoframe/app/ui/PhotoAdviceActivity.java#L101) 可继续创建杂志 |

**导出写到一半取消了，如何处理？**　[MediaOutput.publish](../app/src/main/java/com/memoframe/app/media/MediaOutput.java#L25) 先向系统媒体库插入 `IS_PENDING=1` 的新条目，交给各个格式的写入函数。流关闭且发布成功才清零。写入失败或收到取消异常时，`finally` 只清理这次新建的 URI。[PageDrawing.text](../app/src/main/java/com/memoframe/app/story/PageDrawing.java#L28) 与 [PageDrawing.centerCrop](../app/src/main/java/com/memoframe/app/story/PageDrawing.java#L18) 共用文字折行和裁剪算法，各版式仍负责坐标、配色和图文顺序。

<a id="social"></a>

## 6. 个人中心、社群和通知

| 用户入口 | 如何追踪 |
|---|---|
| 回顾 → 右上角人像 | [ProfileActivity.onResume](../app/src/main/java/com/memoframe/app/ui/ProfileActivity.java#L93) → [ProfileActivity.loadStats](../app/src/main/java/com/memoframe/app/ui/ProfileActivity.java#L251) → [Organizer.profile](../app/src/main/java/com/memoframe/app/media/Organizer.java#L95)。个人中心统计全部索引照片、未隐藏事件、行程以及故事、杂志、旅行三类导出。设置里的 [Organizer.history](../app/src/main/java/com/memoframe/app/media/Organizer.java#L105) 使用全部事件和故事导出，两个数字口径不同 |
| 个人资料和本机社群 | [AccountActivity.onCreate](../app/src/main/java/com/memoframe/app/ui/AccountActivity.java#L15) → [SocialStore.profile](../app/src/main/java/com/memoframe/app/social/SocialStore.java#L32)。[fragment_community.xml](../app/src/main/res/layout/fragment_community.xml) → [CommunityFragment.load](../app/src/main/java/com/memoframe/app/ui/CommunityFragment.java#L63) → [SocialStore.feed](../app/src/main/java/com/memoframe/app/social/SocialStore.java#L83)。All、Friend、Mine 筛选本地记录。[SocialExamples.add](../app/src/main/java/com/memoframe/app/social/SocialExamples.java#L12) 导入可移除的演示数据 |
| 发布、点赞、评论 | [view_social_compose.xml](../app/src/main/res/layout/view_social_compose.xml) → [SocialComposeActivity.save](../app/src/main/java/com/memoframe/app/ui/SocialComposeActivity.java#L64) → [SocialStore.publish](../app/src/main/java/com/memoframe/app/social/SocialStore.java#L54)。列表点击调用 [SocialStore.like](../app/src/main/java/com/memoframe/app/social/SocialStore.java#L119) / [SocialStore.comment](../app/src/main/java/com/memoframe/app/social/SocialStore.java#L137)，按帖子 ID 刷新单个卡片。[SocialPostActivity.load](../app/src/main/java/com/memoframe/app/ui/SocialPostActivity.java#L22) 查看完整图文 |
| 在线登录、好友和动态 | [OnlineCommunityActivity.login](../app/src/main/java/com/memoframe/app/ui/OnlineCommunityActivity.java#L43) → [CommunityClient.authenticate](../app/src/main/java/com/memoframe/app/social/CommunityClient.java#L32)。[OnlineCommunityActivity.friends](../app/src/main/java/com/memoframe/app/ui/OnlineCommunityActivity.java#L214) / [OnlineCommunityActivity.compose](../app/src/main/java/com/memoframe/app/ui/OnlineCommunityActivity.java#L198) / [OnlineCommunityActivity.notifications](../app/src/main/java/com/memoframe/app/ui/OnlineCommunityActivity.java#L233) → [CommunityClient.request](../app/src/main/java/com/memoframe/app/social/CommunityClient.java#L75) → [CommunityClient.fetch](../app/src/main/java/com/memoframe/app/social/CommunityClient.java#L82)。在线服务需要另行配置，游客的本机动态不会自动上传 |
| 在线共同相册 | [SharedAlbumActivity.showAlbum](../app/src/main/java/com/memoframe/app/ui/SharedAlbumActivity.java#L76) / [SharedAlbumActivity.manage](../app/src/main/java/com/memoframe/app/ui/SharedAlbumActivity.java#L124) / [SharedAlbumActivity.upload](../app/src/main/java/com/memoframe/app/ui/SharedAlbumActivity.java#L146) → [CommunityClient.encodePhotos](../app/src/main/java/com/memoframe/app/social/CommunityClient.java#L61) → [album_request](../server/community.py#L127)。所有者邀请已建立关系的好友，接受邀请后浏览者可查看，编辑者还可上传及移除自己上传的照片。最终权限以服务端校验为准 |
| 提醒、收件箱和组件 | [MainActivity.onCreate](../app/src/main/java/com/memoframe/app/MainActivity.java#L15) → [DailyMemoryWorker.schedule](../app/src/main/java/com/memoframe/app/revisit/DailyMemoryWorker.java#L34) → [DailyMemoryWorker.doWork](../app/src/main/java/com/memoframe/app/revisit/DailyMemoryWorker.java#L40)。回忆候选见 [Recalls.today](../app/src/main/java/com/memoframe/app/revisit/Recalls.java#L32)。[LocalInbox.add](../app/src/main/java/com/memoframe/app/revisit/LocalInbox.java#L31)、[InboxActivity.render](../app/src/main/java/com/memoframe/app/ui/InboxActivity.java#L19) 和 [NotificationPreferencesActivity.render](../app/src/main/java/com/memoframe/app/ui/NotificationPreferencesActivity.java#L20) 管理本地消息、已读与偏好。桌面入口见 [MemoryWidget.onUpdate](../app/src/main/java/com/memoframe/app/revisit/MemoryWidget.java#L19)、[TripWidget.onUpdate](../app/src/main/java/com/memoframe/app/trip/TripWidget.java#L22) |

### 服务端如何验证请求

Android APK 使用 Java，独立服务运行 [server/community.py](../server/community.py)，启动参数见 [服务说明](../server/README.md)。[handle_request](../server/community.py#L547) 接收请求，[route](../server/community.py#L591) 按路径分发。注册、登录、邮箱验证码走 [authenticate](../server/community.py#L618)。受保护路径先走 [authenticated_user](../server/community.py#L340)，再调用以下处理函数。

| 路径 | 处理函数 | 追问时关注 |
|---|---|---|
| `/v1/me` 等账户接口 | [account_request](../server/community.py#L351) | 身份取自会话。客户端保存会话与模型令牌共用 [KeystoreText.seal](../app/src/main/java/com/memoframe/app/data/KeystoreText.java#L29) / [KeystoreText.open](../app/src/main/java/com/memoframe/app/data/KeystoreText.java#L37)，分别使用不同密钥别名 |
| `/v1/friends` | [friend_request](../server/community.py#L381) | 申请、接受、移除、屏蔽。关系检查见 [accepted](../server/community.py#L70)、[blocked](../server/community.py#L80) |
| `/v1/posts` | [post_request](../server/community.py#L429) | [visible](../server/community.py#L90) 检查可见性，[decode_photo](../server/community.py#L334) 共用上传图片校验 |
| `/v1/notifications` | [notification_request](../server/community.py#L511) | [notify](../server/community.py#L102) 记录互动通知，由登录用户拉取 |
| `/v1/albums` | [album_request](../server/community.py#L127) | 查所有者、成员角色及接受状态。v6 本地共享空间表仅保留兼容性，不提供在线授权 |

<a id="changes"></a>

## 7. 重构前后对照

| 原先的问题 | 现在改代码找这里 | 用什么验证 |
|---|---|---|
| 多个页面各自判断何时重扫，照片和视频的缓存条件分散 | [MediaIndex.decide](../app/src/main/java/com/memoframe/app/media/MediaIndex.java#L76) 决定跳过、复查授权或扫描。图库和回顾共用刷新入口，主动重扫保留强制刷新。[MediaLibrary.reviewSource](../app/src/main/java/com/memoframe/app/media/MediaLibrary.java#L48) 集中管理权限、排除、待清理、已回收、隐藏事件条件。通知和回顾再按各自日期规则处理 | [MediaIndexTest](../app/src/test/java/com/memoframe/app/media/MediaIndexTest.java)、[AlbumRulesStoreTest](../app/src/androidTest/java/com/memoframe/app/AlbumRulesStoreTest.java)、[RecallsTest](../app/src/androidTest/java/com/memoframe/app/RecallsTest.java)、[ReviewLibraryTest](../app/src/androidTest/java/com/memoframe/app/ReviewLibraryTest.java) |
| 主页用多个布尔参数表示加载原因，视频首屏和播放列表重复按时间筛选 | [DiscoverFragment.refresh](../app/src/main/java/com/memoframe/app/ui/DiscoverFragment.java#L218) 使用枚举描述触发原因。[DiscoverFragment.selectedModeId](../app/src/main/java/com/memoframe/app/ui/DiscoverFragment.java#L128) 负责控件回显。[VideoStore.feed](../app/src/main/java/com/memoframe/app/media/VideoStore.java#L135) 统一视频日期边界，待清理列表继续读取完整队列 | [ReviewRangeTest](../app/src/test/java/com/memoframe/app/ReviewRangeTest.java)、[NewFeaturesTest.videoPreviewAndPlayerIncludeBothDateBoundaries](../app/src/androidTest/java/com/memoframe/app/NewFeaturesTest.java#L25)、[VideoUiTest](../app/src/androidTest/java/com/memoframe/app/ui/VideoUiTest.java) |
| 每个工具页先生成隐藏按钮再复制到菜单 | [ToolActivity.action](../app/src/main/java/com/memoframe/app/ui/ToolActivity.java#L54) 直接添加菜单项，[RevisitActivity.slider](../app/src/main/java/com/memoframe/app/ui/RevisitActivity.java#L260) 仅在操作时创建调节控件。时间线移除三个常驻隐藏按钮，保留顶部切换、标题选择和原间距 | [RevisitUiTest](../app/src/androidTest/java/com/memoframe/app/RevisitUiTest.java)、[ReviewLayoutTest](../app/src/androidTest/java/com/memoframe/app/ui/ReviewLayoutTest.java)、[TrashUiTest](../app/src/androidTest/java/com/memoframe/app/TrashUiTest.java) |
| 页面重复提交后台任务、捕获异常并切回 UI 线程 | [ScreenTasks.run](../app/src/main/java/com/memoframe/app/ui/ScreenTasks.java#L15) 统一投递。[CommunityFragment.updatePost](../app/src/main/java/com/memoframe/app/ui/CommunityFragment.java#L180) 按帖子 ID 更新点赞和评论。表单校验、扫描取消和并发请求序号由页面保留 | [NavigationRegressionTest](../app/src/androidTest/java/com/memoframe/app/ui/NavigationRegressionTest.java)、[GalleryUiTest](../app/src/androidTest/java/com/memoframe/app/ui/GalleryUiTest.java) |
| 首页、手账、相册、统计页和行程列表自行写查询 | [MediaLibrary.creationCovers](../app/src/main/java/com/memoframe/app/media/MediaLibrary.java#L62)、[PhotoPlaceStore.album](../app/src/main/java/com/memoframe/app/media/PhotoPlaceStore.java#L20)、[Organizer.profile](../app/src/main/java/com/memoframe/app/media/Organizer.java#L95)、[TripStore.manual](../app/src/main/java/com/memoframe/app/trip/TripStore.java#L133) 负责读取。[ProfileActivity.loadStats](../app/src/main/java/com/memoframe/app/ui/ProfileActivity.java#L251) 一次加载，[Organizer.periods](../app/src/main/java/com/memoframe/app/media/Organizer.java#L72) 共用月历与年历查询 | [OrganizerTest](../app/src/androidTest/java/com/memoframe/app/OrganizerTest.java)、[PlacePresentationTest](../app/src/androidTest/java/com/memoframe/app/ui/PlacePresentationTest.java)、[StudioRegressionTest](../app/src/androidTest/java/com/memoframe/app/ui/StudioRegressionTest.java) |
| 多种渲染器重复申请、发布、回滚文件 | [MediaOutput.publish](../app/src/main/java/com/memoframe/app/media/MediaOutput.java#L25) 管理输出条目。[PageDrawing.text](../app/src/main/java/com/memoframe/app/story/PageDrawing.java#L28) 控制限行，[PageDrawing.centerCrop](../app/src/main/java/com/memoframe/app/story/PageDrawing.java#L18) 按中心裁剪。[PhotoViews.thumbnail](../app/src/main/java/com/memoframe/app/ui/PhotoViews.java#L72) 和 [PhotoViews.fullImage](../app/src/main/java/com/memoframe/app/ui/PhotoViews.java#L81) 区分封面裁切与详情完整展示 | [NewFeaturesTest.failedOrCancelledPublicationRemovesOnlyItsPendingEntry](../app/src/androidTest/java/com/memoframe/app/NewFeaturesTest.java#L46)、[StoryStoreTest](../app/src/androidTest/java/com/memoframe/app/StoryStoreTest.java)、[StudioRegressionTest](../app/src/androidTest/java/com/memoframe/app/ui/StudioRegressionTest.java) |
| 本机社群与 AI 两份令牌读写，发帖与上传相册各自压图 | [KeystoreText.seal](../app/src/main/java/com/memoframe/app/data/KeystoreText.java#L29) / [KeystoreText.open](../app/src/main/java/com/memoframe/app/data/KeystoreText.java#L37) 共用已有存储格式。[CommunityClient.encodePhotos](../app/src/main/java/com/memoframe/app/social/CommunityClient.java#L61) 共用 1024 像素、JPEG 质量 82 的上传流程 | [NewFeaturesTest.androidClientRegistersAuthenticatesAndPublishes](../app/src/androidTest/java/com/memoframe/app/NewFeaturesTest.java#L127)、[社群测试](../server/test_community.py) |
| 服务端分发函数混有账户、好友、动态和通知 SQL | [route](../server/community.py#L591) 做路由，授权后进入各业务函数。[friend_request](../server/community.py#L381) 共用关系解除后的共同相册成员清理逻辑 | [可见性和账户测试](../server/test_community.py) |
| 新装与升级各自维护脚本序列，旧 SQL 存了两份 | [stageMemoAssets](../app/build.gradle#L6) 从 [docs/db](db) 打包 14 份脚本，[MemoryDb.onUpgrade](../app/src/main/java/com/memoframe/app/data/MemoryDb.java#L44) 顺序执行。数据库版本继续为 14 | [MemoryDbTest](../app/src/androidTest/java/com/memoframe/app/MemoryDbTest.java)、[本地表结构验证](tools/verify_social_schema.py) |

完整文件清单见 [工程整理记录](REFACTOR.md)。功能迭代历史见 [变更记录](CHANGELOG.md)。

<a id="questions"></a>

## 8. 课堂常问的实现细节

**怎么从界面追到 SQL？**　以「回顾 → 个人中心」为例，在 [fragment_discover.xml](../app/src/main/res/layout/fragment_discover.xml) 搜 `discover_profile`，打开 [DiscoverFragment.onViewCreated](../app/src/main/java/com/memoframe/app/ui/DiscoverFragment.java#L49) 看点击监听。从 [ProfileActivity.loadStats](../app/src/main/java/com/memoframe/app/ui/ProfileActivity.java#L251) 的 `stores.organizer` 跳到 [Organizer.profile](../app/src/main/java/com/memoframe/app/media/Organizer.java#L95)，再在 [建表目录](db) 搜 `memory_event`。其他入口按这个顺序找控件、监听器、业务方法和表名。

**连点筛选会不会把旧数据画回来？**　[DiscoverFragment.refresh](../app/src/main/java/com/memoframe/app/ui/DiscoverFragment.java#L218) 每次增加 `revision`，取消上次扫描，旧任务交付时比较版本。[ScreenTasks.run](../app/src/main/java/com/memoframe/app/ui/ScreenTasks.java#L15) 负责检查当前页面是否仍然存在。这两处分别解决返回先后顺序和页面销毁问题。

**相似图为什么分九段？**　64 位指纹最多有 8 位不同，分成 9 个互不重叠的区间时，至少有一段完全相同。用相同分段找候选，再核对时间和完整距离。大量纯色图会集中到相同的桶，最坏情况仍可能需要两两比较。[SimilarPhotos.bucket](../app/src/main/java/com/memoframe/app/media/SimilarPhotos.java#L140) · [SimilarPhotos.group](../app/src/main/java/com/memoframe/app/media/SimilarPhotos.java#L105) · [ScaleSmokeTest](../app/src/androidTest/java/com/memoframe/app/ScaleSmokeTest.java)

**如何保证行程导入到一半报错后能重试？**　[TripStore.importGuide](../app/src/main/java/com/memoframe/app/trip/TripStore.java#L192) 将一批站点放在同一个 SQLite 事务里，全部合法才标记成功。[StudioRegressionTest](../app/src/androidTest/java/com/memoframe/app/ui/StudioRegressionTest.java) 同时检查手动行程和错误导入回滚。

**为什么本机统计与热力图数字不同？**　[Organizer.totals](../app/src/main/java/com/memoframe/app/media/Organizer.java#L111) 读取此刻的整理状态。[ActivityHistory.record](../app/src/main/java/com/memoframe/app/revisit/ActivityHistory.java#L14) 按天去重记录历史，隔日再次查看会增加一条。回顾记录从 v10 开始逐日累计，升级时按已知的最后一次查看时间补录。

**如何演示隐私边界？**　游客只使用样片也能回顾与创作。打开 [AlbumFilterActivity](../app/src/main/java/com/memoframe/app/ui/AlbumFilterActivity.java) 可以排除相册。云端解读由用户发起，共同相册由用户选择要上传的照片。课堂演示用内置样片和测试账号，服务配置见 [部署指南](../server/DEPLOYMENT.md)。

<a id="tests"></a>

## 9. 验证入口

- JVM 测试位于 [src/test](../app/src/test/java/com/memoframe/app)。先讲 [MediaIndexTest](../app/src/test/java/com/memoframe/app/media/MediaIndexTest.java) 的刷新判断，再讲 [ActivityHistoryTest](../app/src/test/java/com/memoframe/app/ActivityHistoryTest.java) 与 [CityIdentityTest](../app/src/test/java/com/memoframe/app/CityIdentityTest.java) 的统计规则。
- 设备测试位于 [src/androidTest](../app/src/androidTest/java/com/memoframe/app)。[ReviewLibraryTest](../app/src/androidTest/java/com/memoframe/app/ReviewLibraryTest.java) 验证从 v1 升级并恢复照片顺序。[TrashUiTest](../app/src/androidTest/java/com/memoframe/app/TrashUiTest.java) 会创建专用素材并操作系统回收确认，使用隔离模拟器执行。
- [NewFeaturesTest](../app/src/androidTest/java/com/memoframe/app/NewFeaturesTest.java) 内含联网用例，读取模拟器宿主机的 8766 端口。启动独立测试库后再执行完整设备套件。应用配置的开发服务默认端口见 [在线服务文档](../server/README.md)。

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:assembleDebugAndroidTest :app:lintDebug
python -B -m unittest discover -s server -p test_community.py
python -B docs/tools/verify_social_schema.py
```

另开终端运行隔离服务，再从原终端对测试模拟器执行 `.\gradlew.bat :app:connectedDebugAndroidTest`。下列命令每次使用新的测试数据库。

```powershell
$testDb = Join-Path $env:TEMP ("memoframe-" + [guid]::NewGuid() + ".sqlite3")
python -B server/community.py --host 127.0.0.1 --port 8766 --db $testDb
```

<a id="studio-demo"></a>

## 10. 本轮演示与代码定位

| 影像日记 | 影像创作 | 回到那天 |
|---|---|---|
| ![双栏动态](screenshots/studio-social/community.jpg) | ![创作首页](screenshots/studio-social/studio.jpg) | ![日期底片](screenshots/studio-social/day.jpg) |

| 回顾操作区 | 画报调整 | 从系统相册取回的导出结果 |
|---|---|---|
| ![日期与喜欢并排](screenshots/studio-social/reader.jpg) | ![画报选项](screenshots/studio-social/editor.jpg) | ![画报成品](screenshots/studio-social/print.jpg) |

截图使用测试模拟器和样片。上面的社群、创作和日期浏览取自改版过程，连接检查、通知跳转与字体选项按下表验收。

| 现场操作 | 代码位置 | 可以回答的问题 |
|---|---|---|
| 社群点搜索，输入演示人物昵称，切换好友或自己 | [CommunityFragment.search](../app/src/main/java/com/memoframe/app/ui/CommunityFragment.java#L91) 和 [SocialStore.feed](../app/src/main/java/com/memoframe/app/social/SocialStore.java) | 先应用关系和可见性，再给作者、地点和正文绑定查询参数，分页条件也沿用同一筛选 |
| 登录与好友 → 检查服务器连接 | [CommunityClient.checkHealth](../app/src/main/java/com/memoframe/app/social/CommunityClient.java#L34) → [健康接口](../server/community.py) | 请求只读健康接口，检查时不保存候选地址或发送已登录账号的令牌 |
| 好友邀请加入共同相册 → 接受 → 添加照片 | [共享空间](../app/src/main/java/com/memoframe/app/ui/SharedAlbumActivity.java) → [接收通知](../app/src/main/java/com/memoframe/app/ui/OnlineCommunityActivity.java#L307) → [服务端权限用例](../server/test_community.py) | 触发器负责清除过期邀请和失效成员提醒。新增照片按相册和发送者合并未读提醒 |
| 捏合打开前后 3 天 | [DayStackActivity.showDays](../app/src/main/java/com/memoframe/app/ui/DayStackActivity.java#L140) 和 [RecallActivity](../app/src/main/java/com/memoframe/app/ui/RecallActivity.java) | 主图按 ID 定位，中心日期按横向列表当前可见位置更新。长按才进入整理确认 |
| 创作 → 精选海报 → 画报 → 松林 → 黑体 → 靠上 | [EditorialActivity.printEdition](../app/src/main/java/com/memoframe/app/ui/EditorialActivity.java#L235) 和 [MediaOutput](../app/src/main/java/com/memoframe/app/media/MediaOutput.java) | 封面占据上半页，后续图交错排版。以 1000 个逻辑单位为纸宽，预览 720 像素、成品 1440 像素。等比填充时可以选择保留哪一边，白昼模式整图入框 |
