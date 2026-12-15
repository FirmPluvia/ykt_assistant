# 雨课堂助手

独立 Android 客户端，支持标准、荷塘、长江和黄河雨课堂。当前版本 **4.1（内部版本号 71）**，适用于 Android 8.0 及以上版本。

| 功能 | 从哪里开始 |
| --- | --- |
| 签到、入课与旁听 | 首页点「查看课堂」、输入课堂 ID 或扫码入课。可复制本次课堂 ID 分享给好友，能否旁听由雨课堂服务端决定。[课堂 ID 入课](docs/lesson-id-entry.md) · [扫码入课](docs/lesson-qr-entry.md) |
| 位置签到 | 进入课堂后点「查看位置签到状态」，可自定义经纬度再确认提交。[位置签到](docs/location-checkin.md) |
| AI 答题 | 在「我的 → 高级服务 → 配置 AI」填写接口、模型和 Key。在课堂题目中打开「AI 分析」，核对建议后手动提交。[AI 答题](docs/ai-quiz.md) · [课堂答题](docs/classroom-quiz.md) |
| 动态与 PPT | 在「动态」按课程或类型筛选，正在上课的课堂显示「待确认」。课堂可查看签到和课件，支持保存单页、图片版 PPTX 或 ZIP。[动态查看与筛选](docs/activity-cache.md) · [课件查看与保存](docs/slides.md) |
| 定时签到 | 在「我的 → 高级服务」连接自部署的 [ykt-tasks](https://github.com/firmpluvia/ykt_tasks)服务器，选择账号和课程，配置每周时段与轮询窗口。[定时签到](docs/scheduled-checkin.md) |
| 登录与多账号 | 支持二维码、账号密码、短信验证码及 Cookie。在「我的 → 账号管理」添加或切换账号，同服务器账号可同步签到、位置签到和答题。[登录帮助](docs/account-login.md) · [账号管理](docs/multiple-accounts.md) · [同步请求](docs/request-sync.md) |

## 构建、发布与相关文档

* [本机构建说明](android/README.md)
* [本地数据说明](docs/local-storage.md) · [更新检测说明](docs/update-check.md)
* [发布页](https://github.com/FirmPluvia/ykt_assistant/releases) · [安装包下载](https://iwx.mail.qq.com/s?k=ghfjbWswYg8NFoEobt)

## 开源协议

本项目采用 [GPL-3.0](LICENSE) 开源协议。
