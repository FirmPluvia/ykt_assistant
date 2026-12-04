# 雨课堂助手交接文档

当前正式源码为 **4.1 / versionCode 71**。Android 应用位于 `android/`，采用 Java、原生 Android 界面和 OkHttp。正式构建的默认包名为 `com.ykt.assistant`。Starx 构建使用 `starx.ykt.assistant`。离线演示版另有独立源码与包名 `com.ykt.assistant.demo`，对应内部版本号 71。

## 功能入口与代码位置

下列 Java 文件均位于 `android/app/src/main/java/com/ykt/assistant/`。

| 功能 | 入口与关键代码 |
| --- | --- |
| 登录和账号切换 | 「我的 → 账号管理」。`MainActivity` 串接登录界面，`QrLoginController` 管理二维码轮次，`HumanVerification` 承载人机验证，`AccountStore` 和 `SessionVault` 保存账号及当前会话 |
| 签到、课堂 ID 与扫码 | 首页「查看课堂」「使用课堂 ID 入课」「扫码入课」。`MainActivity` 统一准备课堂与确认入课，`QrScanActivity` 和 `LessonQr` 识别与解析二维码，`RainApi` 完成服务请求，`LessonCache` 保存课堂凭证 |
| 位置签到 | 实时课件页「查看位置签到状态」。`LocationCheckin` 解析签到轮次与状态，`LocationCoordinates` 管理坐标输入、恢复和随机范围 |
| 课堂与 AI 答题 | 实时课堂「课堂答题」及「我的 → 配置 AI」。`LessonQuiz` 管理题目、草稿及轮次，`ClassroomQuizDialog` 管理界面，`AiSettings`、`AiClient` 与 `AiQuestion` 管理配置、请求和 JSON 校验，`AnswerImage` 处理主观题图片 |
| 动态和课件 | 「动态」与课堂详情。`ActivityFeed`、`FeedTimeline` 和 `FeedStore` 管理原始游标、本地合并及快照，`LessonReport` 解析课堂详情。`ZoomImageView` 和 `SlideExporter` 负责图片交互及导出 |
| 多账号同步 | 「我的 → 同步请求」及签到、答题卡片。`SyncSettings` 保存各账号选择，`MultiAccountCheckin`、`MultiAccountLocations`、`MultiAccountAnswers` 分别顺序处理入课、位置签到和答题 |
| 更新与弹窗 | `UpdateChecker` 和 `UpdateInfo` 获取并解析远程版本配置。`CardDialog` 统一底部弹出、按内容调整高度和取消操作 |

## 维护时需要保留的行为

### 入课与签到

「查看课堂」、课堂 ID 与扫码最终走同一入课流程。客户端先找同服务器、同账号、同课堂的本机凭证，缺少凭证时等待用户确认后再签到。动态二维码先交给服务端解析，避免把二维码参数中的数字误当课堂 ID。

「复制课堂 ID」只复制本次课的 `lessonId`。朋友粘贴 ID 后走自己的账号认证，能否以旁听身份进入由雨课堂判断。当前协议发送 `joinIfNotIn=true`，客户端没有单独分配旁听角色的接口。服务端的动态码与位置签到要求仍然适用。

位置签到可编辑经纬度。提交前要重新核对课堂、轮次和签到目标。接口接受坐标与最终返回已签到是两个状态。遇到“已提交、待确认”时优先刷新状态，避免对同一轮重复提交。

### 课堂答题与多账号

AI 分析发往用户配置的服务，题干、选项和可选课件图片进入请求。雨课堂会话保留在雨课堂请求链路。AI 回复需校验题目令牌、题型和结构，返回结果绑定发起请求时的题目轮次。自动填入只写本地草稿，仍需用户提交。

同步功能按当前主账号保存开关和目标范围。其他账号使用独立 Cookie 与课堂凭证，逐个处理。答题和位置同步先等待当前账号的确认结果。缺少课堂凭证的目标账号应先单独入课或使用同步入课。主观题图片在各目标账号下独立上传。切换账号、题目、课堂或签到轮次时，应终止不再有效的后续操作。

### 动态、课件与存储

动态筛选只改变展示范围，分页使用原始响应尾记录的 `sort`，包括原样字符串与空格。加载更多优先展开连续本机缓存，再向服务器请求下一页。筛选可利用尚未衔接的旧缓存片段。实时和历史课件分别使用各自的接口与认证链路。导出的 PPTX 由课件图片生成。

Cookie 保存在应用内部私有存储。课堂凭证、动态缓存和 AI Key 使用 Android Keystore 加密。动态缓存优先放在 `Android/data/<包名>/files/activities/`，退出登录后撤销并清理相应缓存。课堂凭证的本地保留期限与服务端有效期独立。详细布局见[本地数据说明](local-storage.md)。

## 构建、发布与更新检测

1. 使用 JDK 17、Gradle 8.10.2、Android SDK 35 和 Build Tools 35.0.0。从 `android/` 执行测试、构建和 Lint。
2. GitHub 工作流位于 `.github/workflows/android.yml`，默认产出调试签名包。Starx 版使用 `-PassistantApplicationId=starx.ykt.assistant` 构建 Release，再用对应的发布密钥签名。Android 覆盖安装要求包名、签名一致，发新版时提高 `versionCode`。
3. 发布前校验 APK 签名、对齐、包名与版本号。源码归档包含构建脚本、Wrapper、测试和文档。签名文件、密码、SDK 本机路径与构建输出单独保管。
4. 更新检查使用有道云笔记。按 `docs/update-manifest.example.json` 填写版本和下载地址，把 UTF-8 JSON 编成 Base64，放进一行全角方括号 `［…］`。客户端比较 `versionCode`，强制更新按 `forceUpdate` 字段控制。实际发布时应确认下载页提供对应包名和签名的安装包。详见[更新检测](update-check.md)。

```sh
sh ./gradlew --no-daemon :app:testDebugUnitTest :app:assembleDebug :app:lintDebug
sh ./gradlew --no-daemon -PassistantApplicationId=starx.ykt.assistant :app:assembleRelease :app:lintRelease
```

## 卡片关闭行为

卡片右上角的 X 触发取消回调。入课和位置提交期间应保留关闭保护，强制更新使用不可取消的卡片。关闭下载进度卡片应取消下载并清理未完成文件。

## 验证与问题定位

可使用单元测试、Debug 构建与 Lint 检查验证正式源码。可在[构建说明](../android/README.md)查看复现命令。测试主要使用模拟服务。真实学校的旁听权限、动态码、签到状态、课堂题型、型号兼容性及 AI 服务响应仍需相应设备与账号验证。

| 现象 | 优先检查 |
| --- | --- |
| 输入 ID 或扫码后无法入课 | 当前雨课堂版本、课堂是否仍在上课、二维码是否有效、服务器是否允许当前账号入课 |
| 其他账号未签到或未答题 | 同服务器范围、目标账号自身会话、课堂凭证、本轮状态及当前账号是否先成功 |
| AI 分析失败 | HTTPS 地址、模型名称、API Key、服务是否支持 JSON 模式，开启课件图片时检查模型视觉能力 |
| 历史课件图片打不开 | 对应账号的查看权限、签名地址有效期，使用「刷新课件」获取当前地址 |
| 动态筛选没有结果 | 当前账号缓存是否包含该课程和类型，按需加载更多动态 |

协议参考见[雨课堂 API](rain-classroom-api.md)、[课堂动态 API](classroom-activity-api.md)与[AI 答题说明](ai-quiz.md)。新版演进见[更新记录](../CHANGELOG.md)。

## 定时签到

「我的 → 高级服务」包含 AI 答题和定时签到。定时签到的服务器、凭证与时段格式见 [定时签到](scheduled-checkin.md)。
