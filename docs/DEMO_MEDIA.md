# 离线演示照片来源

演示素材用于课程答辩和新模块预览，不是用户资料。个人中心中的「添加」按钮会按需将 9 张扩展样片复制到应用私有目录；照片首页原有 6 张基础样片保持不变。样片不会进入系统相册，也不会上传。

新增图片从 Unsplash CDN 取得，保留源照片 ID，缩小为 1280 像素长边并以 JPEG 存入 `app/src/main/assets/demo/`。Unsplash 的[官方许可](https://unsplash.com/license)允许在许可条款范围内免费下载、修改和使用；该许可不是将其图片作为图库服务或图片集合转售的许可。本项目只把少量图片作为本地 UI 测试素材，并保留来源 URL。

| 文件 | 用途 | 源照片 |
| --- | --- | --- |
| `field.jpg` | 草坡、夕照与杂志单页预览 | [Unsplash Photo 1470252649378-9c29740c9fa8](https://images.unsplash.com/photo-1470252649378-9c29740c9fa8) |
| `night.jpg` | 夜空、山景与封面预览 | [Benjamin Vörös 的 Unsplash 页面](https://unsplash.com/photos/phIFdC6lA4E)，原图 ID `1519681393784-d120267933ba` |
| `ocean.jpg` | 海浪与海边行程预览 | [Unsplash Photo 1518837695005-2083093ee35b](https://images.unsplash.com/photo-1518837695005-2083093ee35b) |

作者来源未能从当前 CDN 地址核实的图片，在此以原始照片 ID 留档；Unsplash License 不要求一般项目必须附摄影师署名。图像本身不包含用户照片、屏幕截图或个人资料。新增样片没有真实 GPS；DemoMedia 为位置界面加入带“演示”字样的虚构坐标，供本地功能预览。

