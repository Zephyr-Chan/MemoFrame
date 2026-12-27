# MemoFrame · 影像创作与记忆管理

MemoFrame 是一款用 Java 和 XML 开发的 Android 相册应用。你可以从几年前的同一天开始翻照片，把喜欢的画面整理成时间线，再排成杂志、旅行海报或年度手账。

[下载安装包 MemoFrame.apk](https://github.com/Zephyr-Chan/MemoFrame/raw/refs/heads/main/MemoFrame.apk) · [查看应用源码](app/src/main/java/com/memoframe/app) · [查看界面布局](app/src/main/res/layout)

**版本 1.23.1（27）** · Android 11 及以上 · Java 17

## 第一次使用

1. 在 Android 手机上下载上方 APK，按系统提示安装，打开后选择游客入口。
2. 可以授权读取手机相册，也可以从个人中心导入随包样片。只授权部分照片时，应用只能整理已授权的内容。
3. 在「回顾」选择时间范围和每组数量，开始逐张浏览。想看同一天前后的照片，可从照片页双指捏合展开日期列表。
4. 在「记忆」里按主题建立文件夹，挑选照片组成事件。再去「创作」选一个模板，调整照片顺序和标题，保存草稿或导出成品。

## 五个入口

| 页面 | 可以做什么 |
| --- | --- |
| 回顾 | 分组浏览照片和视频，筛选日期、回看往年今日，复核相似照片和待清理内容。 |
| 社群 | 在本机记录图文，登录在线服务后可添加好友、发布动态、点赞评论和参与共同相册。 |
| 图库 | 按相册与拍摄日期找照片，查看大图、对比选片、批量整理。 |
| 记忆 | 用自定义文件夹管理事件，按时间线浏览。足迹地图按照片位置汇总，旅行站点和攻略由用户手动组织。 |
| 创作 | 将选片制作成故事、画报、杂志和旅行作品，在作品档案中管理草稿、分类和成品。 |

## 在 Android Studio 运行

从 GitHub 克隆或完整解压源码，打开包含 `settings.gradle` 的目录。安装 Android SDK Platform 37，配置能运行项目 Gradle Wrapper 的 JDK，等待首次同步下载依赖。选择 `app`，在 Android 11（API 30）或更高版本的设备上运行。

Windows 也可以在项目根目录用 PowerShell 构建。

```powershell
.\gradlew.bat :app:assembleDebug
```

macOS 或 Linux 在根目录运行 `./gradlew :app:assembleDebug`。生成的安装包位于 `app/build/outputs/apk/debug/app-debug.apk`。仓库根目录的 [MemoFrame.apk](MemoFrame.apk) 是随当前源码提交的预构建版本。

## 从界面找到实现

| 想了解的问题 | 源码入口 |
| --- | --- |
| 底部导航怎样切换、返回时怎样恢复 | [MainActivity.java](app/src/main/java/com/memoframe/app/MainActivity.java) 与 [主页 XML](app/src/main/res/layout/activity_main.xml) |
| 照片授权、索引和相似图整理 | [media](app/src/main/java/com/memoframe/app/media) |
| 回顾候选和浏览进度 | [revisit](app/src/main/java/com/memoframe/app/revisit) |
| 地图、手动行程和轨迹 | [trip](app/src/main/java/com/memoframe/app/trip) |
| 图文排版和导出 | [story](app/src/main/java/com/memoframe/app/story) 与 [magazine](app/src/main/java/com/memoframe/app/magazine) |
| 本机动态、在线请求与服务端权限 | [social](app/src/main/java/com/memoframe/app/social) 与 [server/community.py](server/community.py) |

### 本机数据库

[MemoryDb.java](app/src/main/java/com/memoframe/app/data/MemoryDb.java) 通过 `SQLiteOpenHelper` 管理手机上的 `memory.db`，当前版本是 14。首次打开时，`onCreate()` 执行 [schema.sql](app/src/main/assets/db/schema.sql) 直接建好当前数据库。旧设备由 `onUpgrade()` 读取 [migrations.sql](app/src/main/assets/db/migrations.sql)，只执行尚未应用的版本段。例如第 12 版升级到第 14 版只执行第 13、14 段。

## 可选的在线社群

游客演示和本机整理可以离线使用。要在两台设备之间演示好友、动态和共同相册，两端需连接同一个社群服务。项目附有使用 Python 标准库与 SQLite 编写的[服务端](server/community.py)。

在项目根目录启动本机服务进行模拟器联调：

```powershell
python server/community.py --host 127.0.0.1 --port 8765 --db server/community.sqlite3
```

Android Studio 模拟器访问电脑上的服务时，服务器地址填 `http://10.0.2.2:8765`。真机联调需要使用手机可访问的服务地址。在线服务使用独立的账号数据库，游客日记只保存在本机。

## 素材与许可

演示素材、端侧识别模型及地图数据随应用提供，相关许可与说明见 [assets/licenses](app/src/main/assets/licenses)。
