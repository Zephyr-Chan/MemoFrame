# 冻结依赖和开源来源

| 依赖 | 锁定版本 | 实际用途 |
| --- | --- | --- |
| Android Gradle Plugin / Gradle | 9.3.3 / 9.5.0 | 编译、构建和测试 |
| AppCompat / Activity / RecyclerView | 1.8.0 / 1.13.0 / 1.2.1 | Java/XML 主题、Activity Result、影像网格 |
| Glide | 4.16.0 | 照片和私有副本的缩略图 |
| CameraX | 1.5.3 | 相机生命周期、预览和 JPEG 拍摄 |
| WorkManager | 2.10.1 | 组件刷新及非精确定时回顾 |
| JUnit / AndroidX Test Runner / UiAutomator | 4.13.2 / 1.7.0 / 2.3.0 | 单测、设备验证、相机和系统交互 |

应用自行编写的业务代码全部使用 Java。AndroidX 发布版可有 Kotlin 等内部依赖，应用数据库由 SQLiteOpenHelper 管理。

## 源码与许可证

- Glide 使用 Maven 成品。保留 [上游完整许可证](https://github.com/bumptech/glide/blob/v4.16.0/LICENSE) 和相应声明。已经将许可证及第三方声明打包到应用 assets。
- AndroidX 通过 Google Maven 使用发布版。Apache 2.0 正文和本项目使用说明随源码及 APK 一并保存。
- Keepix 的公开介绍提供媒体扫描、滑动整理、指纹缓存和候选分桶的设计参考。未取得可核验的原仓库版本及许可证，当前 Java 扫描、dHash 和分桶逻辑独立编写。 [作者公开介绍](https://github.com/QuentinCrane#-keepix看了么)
- TraceCam 的公开说明展示参考图叠加。仓库未见明确许可，当前 CameraX 叠加、滑杆和记录逻辑独立实现。 [TraceCam 仓库](https://github.com/Mav1101/TraceCam)
- PhotoEditor 采用 MIT，uCrop 采用 Apache 2.0。编辑器使用自己的归一化裁剪参数与 Canvas，使草稿可以重放且预览与导出共享一套渲染。两个参考库未加入运行时依赖。 [PhotoEditor](https://github.com/burhanrashid52/PhotoEditor) · [uCrop](https://github.com/Yalantis/uCrop)

第三方源码修改记录为空。运行时权限、扫描、故事和回访规则在本工程内实现。 [应用内开源声明](../app/src/main/assets/licenses/NOTICE.txt)

## 演示照片与首页封面

本项目使用 ChatGPT 内置图像生成功能创建四张样片，提示主题分别为东亚海岸山岬、潮水与礁石、老街石桥和窗边的茶。均为自然光下的写实旅行照片，画面无文字、水印或可识别人物。JPEG 存于 `app/src/main/assets/demo/`。应用按需导入六张，其中海岸和石桥各复制一张用于相似识别。示例日期也由应用生成。
