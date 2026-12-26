# 冻结依赖和开源来源

| 依赖 | 锁定版本 | 实际用途 |
| --- | --- | --- |
| Android Gradle Plugin / Gradle | 9.3.3 / 9.5.0 | 编译、构建和测试 |
| AppCompat / Activity / RecyclerView | 1.8.0 / 1.13.0 / 1.2.1 | Java/XML 主题、Activity Result、影像网格 |
| AndroidX ViewPager2 | 1.0.0 | 大图翻页与邻页预加载 |
| Glide | 4.16.0 | 照片和私有副本的缩略图 |
| CameraX | 1.5.3 | 相机生命周期、预览和 JPEG 拍摄 |
| WorkManager | 2.10.1 | 组件刷新及非精确定时回顾 |
| JUnit / AndroidX Test Runner / UiAutomator | 4.13.2 / 1.7.0 / 2.3.0 | 单测、设备验证、相机和系统交互 |

应用自行编写的业务代码全部使用 Java。AndroidX 发布版可有 Kotlin 等内部依赖，应用数据库由 SQLiteOpenHelper 管理。本版没有引入 Room 或地图 SDK；地点来自 Android EXIF、系统 Geocoder、位置 API 与经纬度数据，地图相册和路线图、杂志页、旅行作品由 Canvas 绘制。地图相册暂无街道瓦片底图；共享空间目前是待后端接入的本地数据模型。

## 源码与许可证

- Glide 使用 Maven 成品。保留 [上游完整许可证](https://github.com/bumptech/glide/blob/v4.16.0/LICENSE) 和相应声明。已经将许可证及第三方声明打包到应用 assets。
- AndroidX 通过 Google Maven 使用发布版。Apache 2.0 正文和本项目使用说明随源码及 APK 一并保存。
- [Keepix / 看了么](https://github.com/QuentinCrane/Keepix) 的本地快照声明版本 2.3.5，Apache License 2.0，Copyright 2026 QuentinCrane。参考照片整理卡片、手势反馈、批次进度、相似建议和 PhotoCompareScreen 的多图排列。联动缩放和双图创作在拾忆内自行设计实现。核对了 `Toolkit/Keepix-main/` 的 LICENSE、NOTICE、中文说明、截图及界面源码。
- [Media Filter Mobile](https://github.com/yvgui2004/media-filter-mobile) 的本地快照声明版本 0.5.5，MIT，Copyright (c) 2026 赵厚随 (yvgui2004)。参考按日排列、搜索条件、智能相册、长按多选、媒体查看器与退出定位。核对了 `Toolkit/media-filter-mobile-main/` 的 LICENSE、说明及界面、查询源码。
- 两个快照均无可核实的 Git 提交号。版本号取自各自的 `app/build.gradle.kts`。本工程使用独立的 Java/XML 实现，没有引入其 Kotlin 模块、图标、截图、音效、算法源码、模型或本地库。参考点与代码对应关系见[课程设计与答辩](COURSE_DESIGN.md)。
- [去留的产品介绍](https://apps.apple.com/cn/app/id6746814283)及本地 `Toolkit/shiguang-main/README.md` 用于梳理照片回顾、日期跳转与整组复核。拾光目录未见明确许可证，Android 界面和数据流程独立实现。`Toolkit/Memory-Link-main/` 仅作说明参考，未纳入构建。
- TraceCam 的公开说明展示参考图叠加。仓库未见明确许可，当前 CameraX 叠加、滑杆和记录逻辑独立实现。 [TraceCam 仓库](https://github.com/Mav1101/TraceCam)
- PhotoEditor 采用 MIT，uCrop 采用 Apache 2.0。编辑器使用自己的归一化裁剪参数与 Canvas，使草稿可以重放且预览与导出共享一套渲染。两个参考库未加入运行时依赖。 [PhotoEditor](https://github.com/burhanrashid52/PhotoEditor) · [uCrop](https://github.com/Yalantis/uCrop)

本轮只对照本地仓库中的源码和说明，未安装或反编译单独存放的 Keepix APK。第三方源码修改记录为空。运行时权限、扫描、故事和回访规则在本工程内实现。 [应用内开源声明](../app/src/main/assets/licenses/NOTICE.txt)

## 演示照片与首页封面

本项目使用图像生成创建四张基础样片，主题为东亚海岸山岬、潮水与礁石、老街石桥和窗边的茶。另从 Unsplash CDN 加入草坡、星空山景和海浪三张图片，按长边 1280 像素压缩为 JPEG。本地共 7 张不同图像文件，应用可生成 6 张基础样片或 9 张扩展样片，其中海岸和石桥各复制一张用于相似识别。扩展样片的时间与地点都是明确标注的演示数据；地点不代表源图 GPS。图片链接和许可记录见[样片来源](DEMO_MEDIA.md)。

## 竖屏视频与统计

独立照片和视频入口、竖向视频翻页、轻触暂停、长按倍速、分类型统计的交互参考本地 `Toolkit/shiguang-main/README.md`，视频待清理参考 Keepix 的独立整理流程。使用系统 MediaPlayer、TextureView、MediaStore.Video 和 Java/XML 实现，不额外引入第三方播放器。

两段 540 × 960、6 秒、无音轨的演示视频为本工程原创。生成器见 [LandscapeClips.java](tools/LandscapeClips.java)，由 Android Canvas 程序绘制山水、帆船、飞鸟、星月与水面反光，再通过 MediaCodec 和 MediaMuxer 编码为 AVC/MP4。成品存放在 `app/src/main/res/raw/`，正常使用不需要运行生成器，也不会写入用户的系统视频库。

## 影像 AI 调研（1.16.0，未加入运行时）

本轮核对 MediaPipe Image Embedder 的 Android Java 接口、ONNX Runtime Android、NIMA/MUSIQ 和 Qwen3-VL-4B-Instruct 模型卡。未新增推理库、权重或远端服务配置。PyIQA 当前仓库 License 段标为 PolyForm Noncommercial 与适用的 S-Lab 许可，不作为可直接商用分发的默认依赖。具体出处和取舍见 [AI_RESEARCH.md](AI_RESEARCH.md)。

对照了 Toolkit/Keepix-main 的多感知哈希与质量公式，以及 Toolkit/shiguang-main 的回顾状态流程。本轮仍为独立 Java 实现；没有复制 Swift/Kotlin 界面或新增 Toolkit 运行时模块。现有离线技术参考不等同于训练后的审美模型。

- MediaPipe Tasks Vision 0.10.29 / EfficientDet-Lite0：端侧 CPU 目标检测，Java API，模型来源见 APK NOTICE。0.10.14 缺少 x86_64，故升级为 0.10.29，其 AAR 含四个 ABI。
