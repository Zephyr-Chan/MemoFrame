# MemoFrame 拾忆

拾忆是离线运行的 Android 课程设计项目。四个底部入口连接影像库、记忆事件、影像故事、时光回顾和作品档案。

## 打开和运行

- 在 Android Studio 中打开本目录。使用支持 Gradle 9.5.0 的 JDK。本机验证使用 Android Studio 的 JBR 25，业务源码的 Java 编译级别为 17。
- 安装 Android SDK Platform 37 和 Build Tools 36.0.0。系统版本最低 API 30，应用目标 API 36。Gradle Wrapper 锁定 9.5.0，Android Gradle Plugin 锁定 9.3.3。
- 设置 `ANDROID_HOME` 或由 Android Studio 写入本机的 `local.properties`。Windows 上在工程根目录运行下列命令。

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
.\gradlew.bat :app:connectedDebugAndroidTest
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

## 演示相册与手机试装

在「发现」点击「加载演示照片」，或在空影像库使用相同按钮。拾忆会把六张带演示标识的照片复制到应用内媒体目录。无需授予全相册读取权限。测试照片有两组日期和两对用于相似分组的重复样片，安装后也可以从「影像」中的「选择照片」导入个人照片。

Android 11 及以上手机可试装构建出的调试 APK。可通过 USB 拷贝 APK 后在手机打开，或开启 USB 调试后从 Android Studio 选择手机并运行。已有版本可在签名一致时覆盖安装并保留数据。课程演示和小范围试用使用调试 APK。

## 业务路径

1. 在影像库授权扫描，或从系统照片选择器导入。按日期或珍藏筛选，再查看相似建议或滑动整理。
2. 选照片创建记忆事件，或先查看按拍摄时间聚合的候选记忆，再确认标题、故事和标签。事件内可设封面、添加或移出照片、拆分及合并。
3. 从事件或创作页建立双图或时间轴草稿，修改标题、照片说明、顺序和裁剪旋转参数。导出 JPEG 或 PNG 后，在作品档案查看和分享。
4. 从发现页打开往年今日或随机回顾。在事件详情进入时光回访，叠加旧图拍摄新图，手动对比后保存至原事件。
5. 在设置查看统计，管理隐藏的回忆日期与事件，控制通知与主题，或添加桌面组件。

同一素材在不同事件和草稿中复用应用内副本。扫描更新索引，整理操作先记录在待清理队列。系统相册原图的回收只能从该队列发起，需选定照片并经 Android 系统确认。珍藏及被事件、草稿、回访引用的素材受保护。

## 源码定位

- `media/` 处理媒体访问、扫描、缓存指纹和整理队列。`memory/` 处理事件与候选。
- `story/` 处理草稿参数、Canvas 渲染及绑定式导出服务。`revisit/` 处理回访记录、回顾过滤和桌面组件。
- `data/` 持有 SQLiteOpenHelper 和应用作用域的数据入口。`ui/` 和 `res/layout/` 提供 Activity、Fragment、RecyclerView 和原生 XML 界面。
- [SQLite 建表脚本](docs/db/schema_v1.sql)
- [依赖和开源来源](docs/DEPENDENCIES.md)
- [里程碑与验证记录](docs/VERIFICATION.md)
