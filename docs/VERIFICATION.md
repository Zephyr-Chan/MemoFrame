# V1 实施与验证记录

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
