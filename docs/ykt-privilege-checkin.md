# 特权签到状态公开接口文档

本文档面向第三方客户端、Web 前端及其他集成项目，说明如何调用公开状态接口获取「特权签到」当前可用性。

- **鉴权方式**：无需鉴权，公开只读
- **跨域支持**：已开启 CORS（`Access-Control-Allow-Origin: *`，允许 `GET, OPTIONS`），支持浏览器直接调用
- **响应格式**：`application/json; charset=utf-8`
- **时区规范**：所有时间字符串均为北京时间（UTC+8，格式 `YYYY-MM-DD HH:mm:ss`）
- **更新频率**：服务端默认每日北京时间 `07:00` 自动检测更新，亦可能由维护者按需手动触发刷新

## 接口定义

### 获取当前特权签到状态

```http
GET https://ykt-privilege-checkin.bystarx.com/api/status
```

> 将 `ykt-privilege-checkin.bystarx.com` 替换为实际部署的服务域名。

#### 响应头说明

| 响应头 | 值 | 说明 |
| --- | --- | --- |
| `Content-Type` | `application/json; charset=utf-8` | JSON 响应体 |
| `Cache-Control` | `no-store` | 禁用代理与浏览器强缓存，确保获取实时快照 |
| `Access-Control-Allow-Origin` | `*` | 允许任意域名跨域访问 |
| `Access-Control-Allow-Methods` | `GET, OPTIONS` | 支持 `GET` 与预检 `OPTIONS` 请求 |

#### 成功响应示例（`200 OK`）

**1. 正常可用（至少一个入口可用）**

```json
{
  "available": true,
  "status": "可用",
  "updatedAt": "2026-12-26 07:00:12",
  "tasks": {
    "task1": {
      "name": "特权入口一",
      "available": true,
      "status": "可用",
      "updatedAt": "2026-12-26 07:00:05"
    },
    "task2": {
      "name": "特权入口二",
      "available": false,
      "status": "不可用",
      "updatedAt": "2026-12-26 07:00:12"
    }
  }
}
```

**2. 全部不可用**

```json
{
  "available": false,
  "status": "不可用",
  "updatedAt": "2026-12-26 07:00:10",
  "tasks": {
    "task1": {
      "name": "特权入口一",
      "available": false,
      "status": "不可用",
      "updatedAt": "2026-12-26 07:00:04"
    },
    "task2": {
      "name": "特权入口二",
      "available": false,
      "status": "不可用",
      "updatedAt": "2026-12-26 07:00:10"
    }
  }
}
```

**3. 服务异常或尚未检测**

```json
{
  "available": null,
  "status": "服务异常",
  "updatedAt": "2026-12-26 07:00:08",
  "tasks": {
    "task1": {
      "name": "特权入口一",
      "available": null,
      "status": "服务异常",
      "updatedAt": "2026-12-26 07:00:08"
    },
    "task2": {
      "name": "特权入口二",
      "available": null,
      "status": "未检测",
      "updatedAt": null
    }
  }
}
```

## 字段说明

### 顶层字段

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `available` | `boolean \| null` | 全局可用性标识：`true` 可用、`false` 不可用、`null` 服务异常或未检测 |
| `status` | `string` | 全局状态文案，固定枚举：`"可用"` / `"不可用"` / `"服务异常"` / `"未检测"` |
| `updatedAt` | `string \| null` | 最近一次检测时间（北京时间），尚未检测过时为 `null` |
| `tasks` | `object` | 各特权入口独立状态集合，包含 `task1` 与 `task2` |

### `tasks.task1` / `tasks.task2` 字段

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `name` | `string` | 入口显示名称（默认 `"特权入口一"` / `"特权入口二"`） |
| `available` | `boolean \| null` | 该入口可用性：`true` 可用、`false` 不可用、`null` 服务异常或未检测 |
| `status` | `string` | 该入口状态文案：`"可用"` / `"不可用"` / `"服务异常"` / `"未检测"` |
| `updatedAt` | `string \| null` | 该入口最近一次检测时间（北京时间），未检测时为 `null` |

## 状态值与 UI 展示建议

顶层状态根据已启用入口按优先级聚合：`可用` > `不可用` > `服务异常` > `未检测`。

| `available` | `status` | 含义 | 推荐展示样式 |
| --- | --- | --- | --- |
| `true` | `"可用"` | 特权签到通道正常可用 | 绿色徽章 / 正常提示 |
| `false` | `"不可用"` | 特权签到通道当前不可用 | 红色徽章 / 禁用或降级提示 |
| `null` | `"服务异常"` | 检测服务暂时异常，结果未知 | 橙色/黄色徽章 / 提示稍后再试 |
| `null` | `"未检测"` | 尚无历史检测记录 | 灰色徽章 / 等待首次检测 |

## 调用示例

### cURL

```bash
curl -sS https://ykt-privilege-checkin.bystarx.com/api/status
```

### JavaScript / TypeScript（Web / Node）

```js
async function fetchPrivilegeCheckinStatus(baseUrl) {
  const res = await fetch(`${baseUrl.replace(/\/+$/, "")}/api/status`, {
    method: "GET",
    headers: { Accept: "application/json" },
  });
  if (!res.ok) {
    throw new Error(`HTTP ${res.status}`);
  }
  const data = await res.json();
  return {
    available: data.available, // true | false | null
    status: data.status,       // "可用" | "不可用" | "服务异常" | "未检测"
    updatedAt: data.updatedAt,
    tasks: data.tasks,
  };
}
```

### Kotlin（Android / OkHttp）

```kotlin
val request = okhttp3.Request.Builder()
    .url("https://ykt-privilege-checkin.bystarx.com/api/status")
    .get()
    .build()

okHttpClient.newCall(request).execute().use { response ->
    if (!response.isSuccessful) error("HTTP ${response.code}")
    val body = response.body?.string().orEmpty()
    // 使用 kotlinx.serialization 或 Gson 解析 available / status / updatedAt / tasks
}
```

### Python

```python
import requests

resp = requests.get("https://ykt-privilege-checkin.bystarx.com/api/status", timeout=10)
resp.raise_for_status()
data = resp.json()
print(data["status"], data["available"], data["updatedAt"])
```

## 集成注意事项

1. **客户端缓存建议**：服务端数据以日更为主，建议调用方在客户端或本地内存缓存 5~15 分钟，避免高频重复轮询。
2. **空值与容错处理**：`available` 和 `updatedAt` 均可能为 `null`，业务侧判断可用性时请使用严格相等（`available === true`），切勿将 `null` 直接等同于 `false`。
3. **异常降级**：若遇到网络超时或非 `200` 响应（如 `500`），建议前端回退展示为「状态未知」或「服务异常」，避免阻塞主流程。
