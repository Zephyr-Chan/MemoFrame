# MemoFrame 社群服务（开发环境）

## 共同相册 · /v1/albums

服务启动会给原数据库补齐相册、成员和照片表。使用新版服务和相同地址登录。创建者与受邀者先成为已确认好友。相册邀请可从应用内互动通知或共同相册列表查看。接受后移除邀请提醒。新增图片会发送未读合并通知，点开可跳到对应相册。每张共享副本为客户端重新编码的 JPEG，最多 1.5 MB，每次上传 1–6 张。

| 方法 | 路径 | 权限和用途 |
| --- | --- | --- |
| POST / GET | /albums | title 建相册、读取本人相册及邀请 |
| GET / DELETE | /albums/{id} | 生效成员读详情、创建者解散 |
| POST | /albums/{id}/members | 创建者传好友 id 及 role，VIEWER 只读，EDITOR 可贡献，REMOVE 移除或撤回 |
| POST | /albums/{id}/accept 或 /leave | 接受、拒绝或离开 |
| POST | /albums/{id}/photos | 创建者或协作者传 photos 字符串数组，Base64 JPEG，同一用户相同内容去重 |
| GET / DELETE | /albums/{id}/photos/{photoId} | 成员读取，创建者可移除任意共享副本，协作者仅可移除自己的副本 |

每次读图都校验当前角色、邀请状态、相册归属和好友关系。移除与拉黑会撤销对应好友的成员关系。解散相册时级联清理共享副本，本机原图保留。现有部署升级后需要重启服务，模拟器使用 http://10.0.2.2:8765。开发服务使用 HTTP/1.1，客户端按长度读取响应，接口返回图片时设定 no-store。

本服务使用 Python 3 标准库与 SQLite，Android 客户端仍为 Java + XML。运行于回环地址，支持真实 HTTP 交互与跨客户端账号。手机号、邮箱可用作登录名，支持密码认证，以及配置 SMTP 后的邮箱验证码注册、验证码登录与密码重置。短信与微信 OAuth 待开通对应平台。

## 启动

在 MemoFrame 根目录执行：

```powershell
python server/community.py --host 127.0.0.1 --port 8765 --db server/community.sqlite3
```

在模拟器中打开「社群 → 在线社群」，服务器输入 `http://10.0.2.2:8765`，分别注册两个测试账号。复制用户 ID，从另一个账号申请好友，切回接收方确认。发布、点赞和评论后，可进入互动通知查看记录。

USB 真机调试可以执行 `adb reverse tcp:8765 tcp:8765`，在客户端填写 `http://127.0.0.1:8765`。开发构建仅对以上两个回环地址开放 HTTP。正式使用需要独立服务器 HTTPS 域名，客户端填写实际 HTTPS 地址。

## 已实现的接口

| 方法 | 路径 | 行为 |
|---|---|---|
| POST | /v1/register, /v1/login, /v1/logout | 注册、登录、会话撤销 |
| GET | /v1/me | 获取当前身份与唯一 ID |
| GET / POST | /v1/auth/capabilities, /v1/auth/email-code | 查询邮件能力、请求验证码 |
| POST | /v1/auth/email-login, /v1/auth/reset-password | 已验证邮箱登录与密码重置 |
| POST | /v1/session/refresh, /v1/me/delete | 会话续期、密码确认后注销账户 |
| GET / POST | /v1/friends | 查询关系、申请、接受、解除、屏蔽与解除屏蔽 |
| GET / POST | /v1/posts | All/Friend/Mine 分页、发布最多 9 张照片，公开/好友/私密 |
| DELETE | /v1/posts/{id} | 作者删除动态 |
| GET | /v1/posts/{id}/photo/{position} | 通过会话与当下关系验证图片访问 |
| POST | /v1/posts/{id}/like | 幂等点赞/取消 |
| GET / POST | /v1/posts/{id}/comments | 评论读取和写入 |
| GET / POST | /v1/notifications | 按收件人读取，标记已读 |

登录使用 PBKDF2-HMAC-SHA256（600000 轮随机盐），会话令牌使用随机值，数据库仅存摘要。30 日有效期，可退出撤销。客户端 Android Keystore AES-GCM 保存会话。每分钟登录注册次数限制，照片 JPEG 缩略图独立鉴权，关系变化即时影响图片读取。服务尚为开发版，生产环境需要公网 HTTPS、反向代理、备份、监控、账号删除和恢复、可核验验证码渠道，以及独立对象存储和系统推送。当前互动通知是服务器持久化收件箱，进入页面获取最新内容。

## 测试

```powershell
python server/test_community.py
```

测试在临时数据库中注册两个账号，通过实际 HTTP 验证登录、好友接受、关系解除、私密访问、屏蔽、动态照片访问、点赞去重、评论通知与退出会话。

公网部署资源及 Caddy + Docker Compose 配置参见 [DEPLOYMENT.md](DEPLOYMENT.md)。
