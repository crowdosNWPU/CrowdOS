# CrowdOS 校园外场真机多模态实采部署手册 (Campus & Field Crowdsensing Deployment Guide)

> **English Quick Summary**  
> **CrowdOS 2.0** supports zero-CDN, campus/field mobile crowdsensing over local Wi-Fi or a mobile hotspot with real smartphone camera uploads, continuous GPS trajectory streaming, offline ISO/IEC 18004 SVG QR code joining, embedded **H2** database persistence, and optional **passcode** protection.
>
> 1. **Build Fat JAR** (JDK 8+ required, including `keytool`):  
>    `mvn -B clean package -pl crowdos-server -am -DskipTests`
> 2. **Launch Local HTTPS Server** (required by mobile browsers to unlock GPS & camera outside `localhost`):  
>    - **Windows**: `crowdos-server\bin\start-server-https.cmd --port 8443 --storage H2 --passcode NWPU2026`  
>    - **Linux/macOS**: `./crowdos-server/bin/start-server-https.sh --port 8443 --storage H2 --passcode NWPU2026`
> 3. **Join from Phones**: Open the Admin Dashboard (`https://<LAN_IP>:8443/`), click **`📱 扫码加入`** to display the offline SVG QR code, scan on Android/iOS, trust the self-signed certificate once, and start capturing compressed field photos & continuous GPS trajectories in `/worker`.

---

## 1. 部署前准备（环境、网络与防火墙）

### 1.1 运行环境检查

| 依赖项 | 最低要求 | 说明 |
| :--- | :--- | :--- |
| **JDK** | **JDK 8+**（推荐 Eclipse Temurin 8） | **必须安装完整 JDK**（需包含 `keytool` 生成本地 HTTPS 证书，纯 JRE 通常不含 `keytool`） |
| **Maven** | 3.6+（仅首次打包需要） | 若已有 `crowdos-server/target/crowdos-server-1.0.4.jar`，外场电脑无需再装 Maven |
| **终端浏览器** | Chrome / Edge / Safari（现代版本） | 管理控制台 `/` 与移动端 `/worker` 均为零构建离线原生前端，无任何外网 CDN 依赖 |

首次部署前，在仓库根目录构建可执行 Fat JAR：

```bash
mvn -B clean package -pl crowdos-server -am -DskipTests
```

打包完成后确认存在 `crowdos-server/target/crowdos-server-1.0.4.jar`。

### 1.2 局域网与校园 Wi-Fi 网络准备

- **同网段接入**：运行 `crowdos-server` 的主机（笔记本/工作站）与所有采集端手机必须连接到**同一局域网 Wi-Fi 或同一便携路由器/手机热点**。
- **校园网 AP 隔离（Client Isolation）提醒**：许多高校公共校园 Wi-Fi 开启了无线终端互访隔离，会导致手机扫码后一直“连接超时”。**外场实采最佳实践**：使用一台备用手机或 4G/5G 便携路由器开启**个人热点（Personal Hotspot）**，让主机与所有采集手机接入该热点，即可实现 100% 稳定低延迟局域网互通（且即使无外网流量，离线 SVG 二维码与 2D 空间画布仍完全可用）。

### 1.3 防火墙端口放行（8080 / 8443）

请确保主机操作系统防火墙允许局域网设备入站访问 **TCP `8443`**（HTTPS 外场默认端口）及可选 **TCP `8080`**（默认 HTTP 端口）：

- **Windows（管理员 PowerShell）**：
  ```powershell
  New-NetFirewallRule -DisplayName "CrowdOS Server HTTPS (8443)" -Direction Inbound -Protocol TCP -LocalPort 8443 -Action Allow -Profile Private,Domain
  New-NetFirewallRule -DisplayName "CrowdOS Server HTTP (8080)"  -Direction Inbound -Protocol TCP -LocalPort 8080 -Action Allow -Profile Private,Domain
  ```
  > 提示：若连接手机热点时 Windows 将网络识别为「公用网络（Public）」，请先在系统网络设置中将该 Wi-Fi 切换为「专用网络（Private）」，或将上述 `-Profile` 调整为 `Private,Public`。
- **Linux（Ubuntu / Debian `ufw`）**：
  ```bash
  sudo ufw allow 8443/tcp
  sudo ufw allow 8080/tcp
  ```
- **Linux（CentOS / Rocky `firewalld`）**：
  ```bash
  sudo firewall-cmd --add-port=8443/tcp --add-port=8080/tcp --permanent
  sudo firewall-cmd --reload
  ```
- **macOS**：首次启动 Java 监听时在系统弹窗点击 **「允许（Allow）」**，或在「系统设置 → 网络 → 防火墙」中允许 `java` 接收传入连接。

---

## 2. 一键启动本地 HTTPS 服务

### 2.1 为什么手机真机外采必须启用 HTTPS？

现代移动浏览器（Android Chrome、iOS Safari、Edge Mobile）实施严格的安全上下文策略（**Secure Context**）：当网页通过非 `localhost` 的明文 `http://192.168.x.x:8080/worker` 打开时，浏览器会直接禁用 `navigator.geolocation`（真实 GPS 定位）并限制相机采集能力。使用 CrowdOS 提供的一键 HTTPS 启动脚本即可零门槛解决该限制。

### 2.2 Windows 与 Linux/macOS 启动命令

**推荐校园外场完整启动命令（启用 HTTPS + 嵌入式 H2 数据库 + 外场访问口令）**：

- **Windows（CMD / PowerShell）**：
  ```cmd
  crowdos-server\bin\start-server-https.cmd --port 8443 --storage H2 --passcode NWPU2026
  ```
- **Linux / macOS（Bash）**：
  ```bash
  ./crowdos-server/bin/start-server-https.sh --port 8443 --storage H2 --passcode NWPU2026
  ```

**最简一键启动（默认端口 `8443`、默认 `JSON` 存储、免口令）**：

```cmd
# Windows
crowdos-server\bin\start-server-https.cmd
```

```bash
# Linux / macOS
./crowdos-server/bin/start-server-https.sh
```

### 2.3 启动脚本参数说明（`.cmd` 与 `.sh` 完全一致）

| 参数 | 默认值 | 说明 |
| :--- | :--- | :--- |
| `--port <port>` | `8443` | HTTPS 监听端口（范围 `1–65535`） |
| `--host <lan-ip\|hostname>` | 自动探测主局域网 IPv4 | 覆盖自动探测的局域网地址，写入证书 `SAN` 扩展与启动横幅 URL；未指定时自动跳过 WSL/Docker/vEthernet/VPN 虚拟网卡，无法探测时回退 `127.0.0.1` |
| `--passcode <secret>` | *(不启用)* | 开启外场访问口令认证（自动向 Spring Boot 注入 `--crowdos.auth.enabled=true --crowdos.auth.passcode=<secret>`） |
| `--storage JSON\|H2\|MEMORY` | `JSON` | 运行时持久化后端（不区分大小写，自动规范为大写） |
| `--regen-cert` | `false` | 强制重新生成自签名 PKCS12 证书（即使当前 IP 与缓存一致） |
| `-h` / `--help` | — | 打印帮助信息与使用示例 |
| `[extra Spring args...]` | *(无)* | 透传任意 Spring Boot 参数，例如 `--crowdos.storage-dir=./field-exp-01`、`--crowdos.default-algorithm=HeteroCollab` |

### 2.4 自动自签名证书机制

脚本会自动查找 `%JAVA_HOME%\bin\keytool`（或 `PATH` 中的 `keytool`），在仓库根目录下的 **`crowdos-runtime-data/certs/crowdos-selfsigned.p12`**（该目录已配置在 `.gitignore` 中，不会被提交到 Git）生成 2048 位 RSA、有效期 365 天的 PKCS12 证书：

- 证书主体：`CN=CrowdOS Field Server, OU=NWPU CrowdOS, O=NWPU, C=CN`
- 证书 `SAN` 扩展：`SAN=ip:<LAN_IP>,dns:localhost,ip:127.0.0.1`（若 `--host` 为自定义域名则写入 `dns:<HOST>,dns:localhost,ip:127.0.0.1`）
- 证书指纹缓存：脚本同步在同目录写入 `crowdos-selfsigned.san` 标记文件；只要后续更换 Wi-Fi 导致局域网 IP 变化，下次启动时会自动检测并重新签发匹配新 IP 的证书。

---

## 3. 大屏离线扫码加入与手机信任自签名证书

### 3.1 管理控制台开启「📱 扫码加入」

1. 在主机浏览器打开启动横幅中显示的控制台地址：`https://<LAN_IP>:8443/`（首次打开浏览器若提示证书告警，按“高级 → 继续前往”放行）。
2. 若启动时配置了 `--passcode`，控制台会自动弹出 **外场访问口令解锁框**：输入口令后通过 `GET /api/v1/auth/status` 校验并将口令保存在浏览器 `sessionStorage`，后续所有 API、SSE 实时流与照片加载均自动携带鉴权凭据。
3. 点击顶部工具栏的 **`📱 扫码加入`** 按钮打开局域网接入弹窗：
   - 系统自动调用 `GET /api/v1/system/network-info` 列出本机所有可用局域网网卡 IP 并自动选中推荐项；若需指定自定义主机名/反代域名，也可直接在输入框修改目标 URL；
   - 页面内置纯原生 JavaScript **ISO/IEC 18004 QR Code SVG 引擎（`qrcode-svg.js`）**，**零外网依赖**即可直接渲染高清可扫描矢量二维码；
   - 若已开启外场口令，可勾选 **「附带访问口令」**，二维码链接会自动附加 `?passcode=<口令>`，手机扫码打开 `/worker` 时将自动捕获口令并清理地址栏，参与者无需手工输入；
   - 支持 **一键复制链接** 或点击 **下载 `.svg`**，可直接粘贴至课程实验 PPT 或打印张贴在校园采集现场。

### 3.2 手机首次信任自签名证书（解锁 GPS 与摄像头）

由于本地自签名证书不在操作系统公共根证书列表中，每台采集手机**首次**打开 `https://<LAN_IP>:8443/worker` 时会看到安全提示，按以下步骤一次性放行即可：

| 终端平台 | 首次放行操作步骤 | 注意事项 |
| :--- | :--- | :--- |
| **Android（Chrome / Edge）** | 看到“您的连接不是私密连接 (`NET::ERR_CERT_AUTHORITY_INVALID`)” → 点击左下角 **「高级（Advanced）」** → 点击 **「继续前往 `<LAN_IP>`（不安全）」** | 请勿使用微信/QQ/系统扫码器内置受限 WebView 打开，建议扫码后点击右上角 **「在浏览器中打开」** 跳转至 Chrome/Edge |
| **iOS（Safari）** | 看到“此连接非专用连接” → 点击 **「显示详细信息（Show Details）」** → 点击 **「访问此网站（visit this website）」** → 在二次确认弹窗点击 **「访问网站」** | 若仍提示权限受限，检查「设置 → Safari 浏览器 → 位置 / 相机」设置为 **询问** 或 **允许** |

放行并允许浏览器访问 **位置信息（Location）** 与 **摄像头（Camera）** 后，参与者在 `/worker` 页面输入昵称、选择节点类型（`HUMAN` / `UAV` / `VEHICLE`）完成注册即可开始接单采集。

---

## 4. 真机拍照多模态采集、连续 GPS 轨迹与大屏可视化

### 4.1 手机现场拍照压缩与提交

1. 组织者在管理控制台发布或加载校园感知任务，并执行智能派单（如 `STCorrelatedMTA`、`TaskMe`、`HeteroCollab`、`PrivacyTruthfulAuction` 等）。
2. 采集者在手机 `/worker` 的任务卡片中：
   - 点击拍照按钮（`<input type="file" accept="image/*" capture="environment">`）直接调起手机后置摄像头拍摄现场照片（或从相册选取）；
   - 可选填写照片说明（Caption）；
   - 浏览器通过客户端 **Canvas 自适应压缩**：自动将图像长边等比缩放至最大 `800 px`，以 JPEG 质量 `0.72` 起步编码；若压缩后体积大于 `220 KB`，自动按 `0.55` → `0.42` 降档压缩，严格控制在 `<= 480 KB`（服务端同时校验 MIME 白名单 `image/jpeg`、`image/png`、`image/webp` 及最大 `512 KB` 上限），预览区实时展示缩略图与压缩后体积/分辨率徽章（例如 `已压缩 84 KB · 800×600`）。
3. 点击提交后，前端自动完成两步闭环：
   - 第一步：`POST /api/v1/media/upload` 上传压缩图片，获得 `MediaItemView`（含 `id` 与 `/api/v1/media/{id}`）；
   - 第二步：`POST /api/v1/tasks/{taskId}/submissions` 携带 `mediaId` 提交任务数据——**支持纯照片任务提交**（即使未填写数值/分类读数，只要附带照片即可成功提交）。

### 4.2 连续真机 GPS 轨迹上报与室内模拟兜底

- **室外真机连续轨迹**：在 `/worker` 页面的 **「📍 连续轨迹采集」** 卡片中点击 **「开始连续 GPS 上报」**，客户端通过 `navigator.geolocation.watchPosition` 以 **≥ 3 秒节流间隔** 自动向 `POST /api/v1/participants/{id}/trajectory` 上报 `{lat, lng, accuracy, speed, source: "GPS", updateLocation: true}`。服务端会将真实经纬度映射至空间坐标并同步更新参与者当前位置（每名工人自动保留最新 `200` 个轨迹点），手机端迷你画布同步绘制个人轨迹折线并更新已上报点数。
- **室内 / HTTP 演示兜底**：若当前处于室内无 GPS 信号或临时以 HTTP 模式演示，页面会自动给出 HTTPS 提示，同时提供一键 **「🚶 模拟校园漫步上报」** 按钮（`source: "SIMULATED"`），每点击一次即上报一段平滑的校园步行轨迹点，确保实验演示与答辩随时可复现。

### 4.3 管理控制台实时大屏（灯箱、轨迹线与热力图）

- **照片缩略图与全屏灯箱**：任务列表卡片（读取 `task.mediaAttachments`）以及右侧实时动态流（监听 SSE `MEDIA_UPLOADED` 与 `SUBMISSION_RECEIVED`）会实时展示采集照片缩略图；点击任意缩略图即可弹出全屏灯箱预览原图、文字说明、提交者 ID、任务 ID、图片尺寸/大小及一键下载按钮。
- **空间轨迹线与密度热力图图层**：在管理控制台空间地图工具栏勾选 **「轨迹线」** 与 **「热力图」** 复选框（同时支持离线 2D Canvas 与 Leaflet 地图）：
  - **轨迹线图层**：按参与者着色渲染实时移动轨迹折线与方向节点；不仅展示手机端上报的真实 GPS/模拟轨迹，在桌面执行虚拟工人步进（`POST /api/v1/hybrid/step`）时也会自动记录虚拟轨迹并实时刷新。
  - **热力图图层**：基于所有活跃轨迹点与参与者位置叠加平滑径向密度热力晕染，直观识别校园热点采样区域与覆盖盲区。

---

## 5. 存储后端对比与外场安全最佳实践

### 5.1 三种存储模式对比（`--storage JSON | H2 | MEMORY`）

| 维度 | `JSON`（默认） | `H2`（推荐外场实采） | `MEMORY` |
| :--- | :--- | :--- | :--- |
| **启动参数** | `--storage JSON`（默认） | `--storage H2` | `--storage MEMORY` |
| **底层实现** | 原子写入 JSON 文件 + 磁盘媒体目录 | 嵌入式纯 Java H2 2.1.214（单文件 SQL 库，零外置数据库部署） | 纯 JVM 内存，无磁盘持久化 |
| **落盘位置** | `${storageDir}/server-state.json` + `${storageDir}/media/<mediaId>.<ext>` | `${storageDir}/crowdos-h2.mv.db`（3 张表：`crowdos_runtime_snapshot`、`crowdos_media` BLOB、`crowdos_trajectories` 索引表） | 不落盘 |
| **照片与轨迹写入** | 照片二进制独立存文件，轨迹随状态快照落盘 | 照片 BLOB 与每条 GPS 轨迹实时增量写入数据库表，避免高频轨迹引发整份快照重写 | 有界内存缓存 |
| **停机重启恢复** | 支持全量恢复（任务、工人、照片、轨迹） | 支持全量无损恢复（含照片二进制与完整轨迹，且单库文件便于打包归档） | 重启清空 |
| **典型适用场景** | 本地快速体验、轻量桌面演示、人工可读状态检查 | **校园多人外场实采、长时间连续 GPS 采集、课程实验数据留存** | 单元测试、一次性临时沙箱演示 |

> **提示**：默认存储目录为 `./crowdos-runtime-data`。若需为不同外场实验隔离数据目录，可在启动脚本末尾追加 `--crowdos.storage-dir=./crowdos-runtime-data/exp-202605`（单文件 `crowdos-h2.mv.db` 归档与备份非常方便）。

### 5.2 外场安全与运维最佳实践

1. **务必启用外场访问口令（`--passcode`）**：
   - 开放局域网端口时，强烈建议通过 `--passcode <口令>` 开启保护（例如 `--passcode NWPU2026`），防止同网段无关人员误入控制台修改任务或恶意刷写照片。
   - 若仅传额外参数 `--crowdos.auth.enabled=true` 而留空 `crowdos.auth.passcode`，服务端会在启动时自动生成并缓存一个 **6 位随机大写字母数字口令**（在启动 INFO 日志中可见）。
   - 安全机制：口令校验采用常量时间比对（`MessageDigest.isEqual`），拦截全部 `/api/v1/**` 写/读接口；仅免口令放行 `GET /api/v1/system/health`、`GET /api/v1/auth/status`、`OPTIONS` 预检以及静态前端资源（`/`、`/worker`、`/css/**`、`/js/**`）。支持通过请求头 `X-CrowdOS-Passcode` 或查询参数 `?passcode=`（供 SSE `EventSource` 与 `<img>` 标签使用）进行鉴权。
2. **更换网络 / IP 变化时的证书管理**：
   - 每次切换 Wi-Fi 或热点后，重新执行 `start-server-https.cmd` / `./start-server-https.sh` 会自动比对最新局域网 IP 与 `crowdos-selfsigned.san` 缓存，IP 变更时自动重签证书；
   - 如需主动轮换密钥或更换自定义域名，附加 `--regen-cert`（可配合 `--host <新IP或域名>`）即可立即强制重签。
3. **严禁提交运行时数据与私钥至版本库**：
   - `crowdos-runtime-data/` 已加入仓库 `.gitignore`（涵盖自签名证书 `certs/*.p12`、`crowdos-h2.mv.db`、外场照片与真实 GPS 轨迹）。切勿使用 `git add -f` 将外场实采数据或私钥推送到公开仓库；学术发布前请按隐私合规要求对真实照片与经纬度轨迹做脱敏处理。

### 5.3 外场常见故障速查（Troubleshooting）

| 现象 | 常见原因 | 排查与解决方案 |
| :--- | :--- | :--- |
| 手机扫码后页面一直转圈/超时 | 主机防火墙拦截 `8443` 端口，或校园 Wi-Fi 开启了 AP 隔离 | 按 §1.3 放行 TCP `8443`；优先改用手机个人热点将主机与采集手机连至同一局域网；确认在 `📱 扫码加入` 中选择了实际 Wi-Fi 网卡 IP（而非 WSL/Docker/VPN 虚拟地址） |
| 手机点击 GPS 上报提示需要安全上下文 / 无法定位 | 通过 `start-server`（明文 HTTP）而非 `start-server-https` 启动，或手机未授予浏览器定位权限 | 改用 `start-server-https.cmd` / `.sh` 启动 `https://`；按 §3.2 信任自签名证书并在系统设置允许浏览器定位；室内无信号时可点击「🚶 模拟校园漫步上报」 |
| 启动脚本提示未找到 `keytool` | 本机仅安装了 JRE 或 `JAVA_HOME` 未指向完整 JDK 8+ | 安装完整 JDK 8+（如 Eclipse Temurin JDK 8），配置 `JAVA_HOME` 并将 `%JAVA_HOME%\bin`（或 `$JAVA_HOME/bin`）加入 `PATH` |
| 拍照上传返回 HTTP `400` | 图片格式不在白名单或原图绕过前端压缩超过 `512 KB` | 使用 `/worker` 页面内置拍照选择框（自动 Canvas 压缩为 JPEG），避免直接向 API 传超大原图或非 `jpeg/png/webp` 文件 |
| API 返回 HTTP `401 Unauthorized` | 服务端已启用外场口令，但客户端未携带或口令错误 | 在控制台/`/worker` 弹窗重新输入正确口令，或在自定义脚本中附带请求头 `X-CrowdOS-Passcode: <口令>`（SSE/图片链接附带 `?passcode=<口令>`） |

---

## 6. 外场实采 REST / SSE 接口速查

面向需要二次开发或接入外场自动化脚本的团队，Milestone 6 新增的核心接口如下（完整契约可访问 `https://<LAN_IP>:8443/api/v1/openapi.json`）：

| 方法与路径 | 说明 |
| :--- | :--- |
| `GET /api/v1/system/network-info` | 探测服务端可用局域网 IPv4 列表、HTTPS 状态、口令状态与推荐 `/worker` URL |
| `GET /api/v1/auth/status` *(免口令)* | 查询当前口令保护是否启用及传入凭据是否已认证 |
| `POST /api/v1/media/upload` | 上传 Base64 压缩图片（`image/jpeg\|png\|webp`，解码后 `<= 512 KB`），返回 `MediaItemView` |
| `GET /api/v1/media` | 按可选 `taskId` / `participantId` / `limit` 倒序查询媒体元数据列表 |
| `GET /api/v1/media/{id}` | 获取原始图片字节流（支持 `?passcode=`，带 `X-Content-Type-Options: nosniff`） |
| `POST /api/v1/participants/{id}/trajectory` | 上报单条真实 GPS 或模拟轨迹点，并可选同步更新参与者坐标 |
| `GET /api/v1/participants/{id}/trajectory` | 查询指定参与者的历史轨迹点序列（默认上限 `200` 条） |
| `GET /api/v1/trajectories` | 汇总全部参与者的轨迹数据，供控制台轨迹线与密度热力图渲染 |
| SSE `MEDIA_UPLOADED` / `TRAJECTORY_UPDATED` | 通过 `GET /api/v1/events/stream` 实时推送照片上传与轨迹更新事件 |
