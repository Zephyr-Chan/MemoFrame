# MemoFrame 公网部署准备（1.20）

客户端继续使用课程要求的 Android Java 17、原生 XML、Activity、Fragment、SQLiteOpenHelper、SharedPreferences、Service、BroadcastReceiver、AppWidget、CameraX、MediaStore 和 Canvas。Python 负责 Android 客户端之外的独立 HTTP 服务，学校若要求服务端也必须使用 Java，可在答辩后或课程明确要求时迁移接口。游客的相册管理、回顾、创作、通知偏好和足迹在设备中独立运行，适合课堂演示。

## 开通资源

| 项目 | 建议配置 | 用途 |
| --- | --- | --- |
| 云服务器 | Linux，2 核 / 2–4GB RAM / 40GB SSD，公网 IP | 小规模课程演示、好友与图文共享 |
| 域名 | 一个域名或已有域名的子域名，DNS 指向公网 IP | 配置可信 HTTPS |
| 安全组 | TCP 80/443 对外开放，SSH 22 限制到维护者来源 | HTTPS 获取与续签、服务器维护 |
| 邮件服务（可选） | SMTP 服务地址、端口、发件人、账号和应用密码 | 邮箱验证、邮箱验证码登录和密码重置 |
| 模型接口 | 已有 ModelScope Token | 推荐模型 Qwen/Qwen3.8-Flash-Next，已完成真实图文请求 |

以上资源满足本作业初步的多人社群远程演示。当前 JPEG 缩略图与元数据保存至服务端 SQLite 持久卷，小规模不需独立数据库。远端媒体量增长后可迁移对象存储。服务器无需部署 GPU 模型。使用中国大陆云服务器及域名时，按服务商要求完成必要的网站备案或访问手续。

## 部署

已备 Dockerfile、compose.yaml、Caddyfile 和 .env.example。服务器安装 Docker Engine 与 Compose 后，把 server 文件夹上传，进入其目录。复制 `.env.example` 为 `.env`，替换真实域名；启用 SMTP 时填入真实凭据。`MEMOFRAME_OTP_SECRET` 使用独立随机密钥，例如在服务器执行 `openssl rand -hex 32`。环境配置仅在部署机器保存，不进入 Git、APK 或公开日志。

```bash
cd server
cp .env.example .env
# 编辑 .env，填写域名和可选 SMTP 配置
chmod 600 .env
docker compose up -d --build
docker compose ps
curl https://你的域名/v1/health
```

Caddy 自动申请并续签可信证书，负责代理 HTTP API；社区服务容器不映射公网 8765。DNS 与 80/443 开放后验证 `/v1/health` 返回 `{"ok":true}`。在 Android 在线账户页输入 `https://你的域名`，真实注册两个账号后验证好友、照片动态、权限、点赞评论和消息。邮件发信需要真实 SMTP 账户的配置和网络验收。

证书条件参见 [Caddy 官方说明](https://caddyserver.com/docs/automatic-https)。容器环境参见 [Docker Compose 官方文档](https://docs.docker.com/compose/how-tos/environment-variables/set-environment-variables/)。本机未安装 Docker CLI，部署文件需在实际 Linux 服务器执行 Compose 配置及证书验收。

## 账号与登录功能

- 注册密码登录、30 日会话、手动续期、退出并撤销服务器令牌。
- SMTP 配置后，邮箱注册需输入验证码，支持已验证邮箱验证码登录、密码重置。验证码有效期 10 分钟、60 秒发送冷却、最多 5 次错误。测试使用内存邮件接收器，不向真实邮箱发测试邮件。
- 在线账户注销需输入账户密码确认，服务器事务清理账户本人动态、点赞、评论、通知、好友关联和会话。游客数据依然存储在手机上。
- 微信 OAuth 与短信需要各平台独立账号、应用登记、签名/回调和发送资质，当前课程演示先使用游客、密码及可配置邮箱验证码。

Docker 中 SQLite 数据和 Caddy 证书分别保存在持久卷。迁移或更新服务前，将 SQLite 使用在线 backup API 备份并保留证书卷。不要执行带 `-v` 的 Compose down，避免移除持久化数据。
