# CrowdOS v1.7.0 生产级云主机（2C4G VPS）部署与运维实战手册

> **English Quick Summary — Production Cloud VPS Runbook (`v1.7.0`)**  
> Deploy a hardened, HTTPS-enabled **CrowdOS v1.7.0** stack on a low-cost **2 vCPU / 4 GB RAM Cloud VPS** (Aliyun, Tencent Cloud, Hetzner, DigitalOcean) with automatic Let's Encrypt TLS (`Caddy 2`), **PostgreSQL 16 + HikariCP**, **MinIO S3** media storage, **Prometheus + Grafana** observability (`deploy/grafana/crowdos-dashboard.json`), automated daily **cron** backups (`scripts/backup-crowdos.sh`), and verified disaster recovery (`scripts/restore-crowdos.sh --dry-run`).
>
> ```bash
> cp .env.example .env && chmod 600 .env   # fill strong secrets + domain
> docker compose --profile https --profile postgres --profile minio --profile monitoring up -d
> curl -fsS https://<your-domain>/api/v1/system/health
> ```

---

## 1. 架构概览与 2C4G 云主机资源规划

在公网生产环境中，CrowdOS `v1.7.0` 推荐通过 Docker Compose Profile 组合部署以下五个组件（所有业务流量均经由 Caddy 2 统一终止 HTTPS，后端服务仅在 Docker 内网通信）：

```text
  [Android / iOS 4G 手机 /worker & 控制台管理员]
                        │ HTTPS (443) / ACME (80)
                        ▼
               ┌────────────────┐
               │ Caddy 2 (TLS)  │  自动签发/续期 Let's Encrypt 证书 + SSE 零缓冲代理
               └────────┬───────┘
                        │ HTTP (Docker 内网)
                        ▼
           ┌────────────────────────┐      /actuator/prometheus      ┌────────────┐
           │ crowdos-server:1.7.0   │ ◄───────────────────────────── │ Prometheus │
           │ JDK 17 + Vue 3 + RBAC  │                                └─────┬──────┘
           │ 限流 + 安全头 + HikariCP│                                      │
           └───────┬────────┬───────┘                                ┌─────▼──────┐
                   │        │                                        │  Grafana   │
       PostgreSQL  │        │ S3 SigV4                               └────────────┘
                   ▼        ▼
           ┌───────────┐  ┌─────────┐
           │PostgreSQL │  │  MinIO  │
           │ 16-alpine │  │  (S3)   │
           └───────────┘  └─────────┘
```

### 2C4G（2 vCPU / 4 GB RAM / ≥ 40 GB SSD）内存预算建议

| 组件 | Docker Profile | 建议内存占用 | 适用说明 |
| :--- | :--- | :--- | :--- |
| `crowdos-server` (JVM 17) | *(默认启用)* | `~1.0 – 1.5 GB` | 建议在 `.env` 配置 `JAVA_OPTS=-Xms512m -Xmx1280m -XX:+UseG1GC` |
| `postgres` (PostgreSQL 16) | `--profile postgres` | `~256 – 512 MB` | 承载任务、工人、轨迹、多租户与审核记录（HikariCP 默认最大 10 连接） |
| `minio` (S3 对象存储) | `--profile minio` | `~256 – 512 MB` | 承载外场手机拍照与音频/传感器附件（也可用阿里云 OSS / 腾讯云 COS 替代） |
| `caddy` (Caddy 2.8) | `--profile https` | `~40 – 80 MB` | 自动 Let's Encrypt HTTPS + Gzip/Zstd + SSE 透传 |
| `prometheus` + `grafana` | `--profile monitoring` | `~350 – 600 MB` | 采集 `/actuator/prometheus` 业务指标与 JVM/HTTP 延迟监控 |
| **Linux 系统 + 2 GB Swap** | — | 剩余缓冲 | 推荐为 4 GB VPS 配置 **2 GB Swap** 防止突发 GC 或大文件上传 OOM |

> **轻量模式提示**：若团队规模 ≤ 30 人且希望极致省内存（甚至 1C2G VPS），可直接使用嵌入式 H2 + 本地磁盘 `media/` + Caddy HTTPS：仅执行 `docker compose --profile https up -d`，常驻内存仅需约 `600 MB`。

---

## 2. 部署前准备（VPS、Docker、域名解析与防火墙）

### 2.1 安装 Docker Engine 与 Docker Compose v2（Ubuntu 22.04/24.04 / Debian 12）

```bash
# 1. 更新系统并安装基础运维工具（curl, openssl, cron, postgresql-client 用于热备）
sudo apt-get update && sudo apt-get install -y ca-certificates curl gnupg openssl cron postgresql-client

# 2. 安装官方 Docker Engine 与 docker-compose-plugin
curl -fsSL https://get.docker.com | sudo sh
sudo usermod -aG docker "$USER"
newgrp docker

# 3. 验证版本（需 Docker Compose v2.20+）
docker --version
docker compose version

# 4. 可选但推荐：为 2C4G VPS 添加 2 GB Swap 兜底
if [ ! -f /swapfile ]; then
  sudo fallocate -l 2G /swapfile && sudo chmod 600 /swapfile
  sudo mkswap /swapfile && sudo swapon /swapfile
  echo '/swapfile none swap sw 0 0' | sudo tee -a /etc/fstab
fi
```

### 2.2 域名 A 记录配置（Let's Encrypt 必须）

在您的 DNS 服务商（阿里云 DNS / DNSPod / Cloudflare）添加一条 **A 记录**：

- 主机记录：`collect`（完整域名例如 `collect.example.org`）
- 记录值：`<您的 VPS 公网 IPv4>`
- TTL：`600`

在 VPS 上验证域名已生效（若使用 Cloudflare，首次签发证书前请先暂时关闭橙色云朵代理，待证书签发后再决定是否开启）：

```bash
dig +short A collect.example.org
```

### 2.3 云安全组与系统防火墙加固（仅开放 80 / 443）

> **最小暴露原则**：公网入口**仅放行 TCP `80`（ACME 证书校验与自动跳转 HTTPS）和 TCP `443`（HTTPS 业务流量）**，以及受控的 SSH `22` 端口。**严禁**将 `8080`（后端）、`5432`（PostgreSQL）、`9000/9001`（MinIO）、`9090`（Prometheus）或 `3000`（Grafana）直接暴露给 `0.0.0.0/0`！

```bash
# UFW 防火墙仅放行 SSH、HTTP(80)、HTTPS(443)
sudo ufw default deny incoming
sudo ufw default allow outgoing
sudo ufw allow 22/tcp
sudo ufw allow 80/tcp
sudo ufw allow 443/tcp
sudo ufw enable
sudo ufw status verbose
```

同时在云厂商控制台（阿里云安全组 / 腾讯云防火墙 / Hetzner Firewall / DigitalOcean Cloud Firewall）配置完全一致的入站白名单：**仅 TCP 22、80、443**。需要查看 Grafana（`3000`）或 MinIO Console（`9001`）时，通过 SSH 本地端口转发安全访问：

```bash
# 在本地电脑执行：通过加密 SSH 隧道访问远端监控与对象存储后台
ssh -L 3000:127.0.0.1:3000 -L 9090:127.0.0.1:9090 -L 9001:127.0.0.1:9001 ubuntu@collect.example.org
```

---

## 3. 拉取代码与生产 `.env` 安全配置清单

### 3.1 获取部署目录并生成强随机密钥

```bash
sudo mkdir -p /opt/crowdos && sudo chown -R "$USER:$USER" /opt/crowdos
git clone --branch v1.7.0 https://github.com/crowdosNWPU/CrowdOS.git /opt/crowdos
cd /opt/crowdos

# 生成强随机密钥（复制输出填入 .env）
echo "CROWDOS_JWT_SECRET=$(openssl rand -hex 32)"
echo "CROWDOS_DB_PASSWORD=$(openssl rand -base64 24 | tr -dc 'A-Za-z0-9' | head -c 24)"
echo "MINIO_ROOT_PASSWORD=$(openssl rand -base64 24 | tr -dc 'A-Za-z0-9' | head -c 24)"
echo "CROWDOS_ADMIN_PASSWORD=$(openssl rand -base64 18 | tr -dc 'A-Za-z0-9' | head -c 18)"
```

### 3.2 编写生产 `.env`（`cp .env.example .env && chmod 600 .env`）

以下为 **纯外场生产运维模式** 的推荐 `.env` 模板（逐项核对每条安全项）：

```ini
# ==============================================================================
# CrowdOS v1.7.0 Production .env (2C4G VPS)
# 权限必须锁定为 chmod 600 .env，切勿提交到任何 Git 仓库！
# ==============================================================================

# 1. 基础服务与 2C4G JVM 堆内存限制
CROWDOS_PORT=127.0.0.1:8080
JAVA_OPTS=-Xms512m -Xmx1280m -XX:+UseG1GC -XX:MaxGCPauseMillis=200

# 2. 强安全 3 角色 RBAC（ADMIN / REVIEWER / WORKER）
CROWDOS_AUTH_ENABLED=true
CROWDOS_JWT_SECRET=<替换为 openssl rand -hex 32 生成的 64 位随机串>
CROWDOS_ADMIN_USERNAME=admin
CROWDOS_ADMIN_PASSWORD=<替换为高强度管理员密码>
CROWDOS_WORKER_INVITE_CODE=<替换为外场采集员注册邀请码，如 FIELD2026>

# 3. 纯生产运维模式：隐藏 /research 学术实验仿真标签页
CROWDOS_RESEARCH_ENABLED=false

# 4. 自动 Let's Encrypt HTTPS（Caddy 2）
CROWDOS_DOMAIN=collect.example.org
CROWDOS_TLS_DIRECTIVE=tls ops@example.org

# 5. PostgreSQL 16 + HikariCP 连接池（--profile postgres）
CROWDOS_STORAGE_TYPE=POSTGRES
POSTGRES_DB=crowdos
CROWDOS_DB_URL=jdbc:postgresql://postgres:5432/crowdos
CROWDOS_DB_USERNAME=crowdos
CROWDOS_DB_PASSWORD=<替换为强随机数据库密码>
CROWDOS_DB_POOL_MAX_SIZE=10
CROWDOS_DB_POOL_MIN_IDLE=2
CROWDOS_DB_POOL_TIMEOUT_MS=10000

# 6. MinIO / S3 媒体对象存储（--profile minio，也可替换为阿里云 OSS / AWS S3）
CROWDOS_MEDIA_STORAGE_TYPE=S3
CROWDOS_MEDIA_S3_ENDPOINT=http://minio:9000
CROWDOS_MEDIA_S3_BUCKET=crowdos-media
CROWDOS_MEDIA_S3_REGION=us-east-1
CROWDOS_MEDIA_S3_ACCESS_KEY=crowdosminio
CROWDOS_MEDIA_S3_SECRET_KEY=<替换为与 MINIO_ROOT_PASSWORD 一致的强密码>
CROWDOS_MEDIA_S3_PATH_STYLE_ACCESS=true
CROWDOS_MEDIA_S3_KEY_PREFIX=crowdos-media
MINIO_ROOT_USER=crowdosminio
MINIO_ROOT_PASSWORD=<替换为强随机 MinIO 密码>

# 7. 生产限流与安全响应头调优（v1.7.0 crowdos.ops.*）
CROWDOS_RATE_LIMIT_ENABLED=true
CROWDOS_API_RATE_LIMIT_RPM=600
CROWDOS_AUTH_RATE_LIMIT_RPM=60
CROWDOS_UPLOAD_RATE_LIMIT_RPM=120
CROWDOS_SECURITY_HEADERS_ENABLED=true

# 8. 可选：VLM 视觉预审（留空则自动启用内置确定性图像取证，零外部费用）
CROWDOS_VLM_ENABLED=true
CROWDOS_VLM_AUTO_REVIEW=true
CROWDOS_VLM_MIN_PASS_SCORE=70.0
```

> **安全检查清单**：
> - [ ] `chmod 600 .env` 确保非属主不可读；
> - [ ] `CROWDOS_AUTH_ENABLED=true` 且已设置 32+ 字节 `CROWDOS_JWT_SECRET`（防止容器重建后全员会话失效）；
> - [ ] `CROWDOS_DB_PASSWORD` 与 `MINIO_ROOT_PASSWORD` 均已替换默认值；
> - [ ] 纯业务外采项目已设置 `CROWDOS_RESEARCH_ENABLED=false`；
> - [ ] 确认 `CROWDOS_RATE_LIMIT_ENABLED=true` 且根据并发采集人数微调 `CROWDOS_UPLOAD_RATE_LIMIT_RPM`（若大量手机经由同一校园/企业 NAT 出口上传照片，可将 `CROWDOS_API_RATE_LIMIT_RPM` 提高至 `1200`、`CROWDOS_UPLOAD_RATE_LIMIT_RPM` 提高至 `300`）。

---

## 4. 启动完整生产栈与初始化 MinIO Bucket

### 4.1 一键启动全套服务（HTTPS + PostgreSQL + MinIO + 监控）

若直接拉取官方 GHCR 预构建镜像（`ghcr.io/crowdosnwpu/crowdos-server:1.7.0`），可先在 `docker-compose.override.yml` 指定镜像免去 2C4G 云主机本地编译；或直接执行 Compose 构建并启动：

```bash
cd /opt/crowdos

# 启动完整生产栈（Caddy HTTPS + PostgreSQL 16 + MinIO S3 + Prometheus/Grafana）
docker compose --profile https --profile postgres --profile minio --profile monitoring up -d

# 查看所有容器健康状态（等待 crowdos-server 与 postgres 变为 healthy）
docker compose --profile https --profile postgres --profile minio --profile monitoring ps
```

### 4.2 创建 MinIO 媒体存储桶（首次启用 `--profile minio` 必做）

首次启动 MinIO 后，需创建与 `.env` 中 `CROWDOS_MEDIA_S3_BUCKET=crowdos-media` 同名的私有 Bucket（无需公开读权限，所有图片由 `crowdos-server` 经鉴权代理返回）：

```bash
# 通过一次性 minio/mc 容器在 Docker 内网创建 bucket（无需开放 9000/9001 公网端口）
source .env
docker run --rm --network crowdos_default --entrypoint /bin/sh minio/mc -c \
  "mc alias set local http://minio:9000 '${MINIO_ROOT_USER}' '${MINIO_ROOT_PASSWORD}' && mc mb --ignore-existing local/${CROWDOS_MEDIA_S3_BUCKET}"
```

*(提示：若您的目录名不是 `crowdos`，可通过 `docker network ls` 确认 Compose 网络名后替换 `--network` 参数。)*

---

## 5. 上线验收：HTTPS、手机 4G 实采与 Prometheus/Grafana 监控

### 5.1 校验 HTTPS 证书、核心健康与安全响应头

```bash
# 1. 校验公网 HTTPS 与应用健康（预期返回 {"status":"UP","version":"1.7.0",...}）
curl -fsS https://collect.example.org/api/v1/system/health

# 2. 校验安全响应头与限流响应头（确认 X-Content-Type-Options / X-Frame-Options / Permissions-Policy）
curl -fsSI https://collect.example.org/

# 3. 校验对象存储连通性（使用 ADMIN 登录后的 JWT 或 API Key）
curl -fsS -H "X-CrowdOS-Api-Key: <your-api-key>" https://collect.example.org/api/v1/system/media-storage
```

预期响应头应包含：
- `X-Content-Type-Options: nosniff`
- `X-Frame-Options: SAMEORIGIN`
- `Referrer-Policy: strict-origin-when-cross-origin`
- `Permissions-Policy: camera=(self), geolocation=(self), microphone=(self)`（允许移动端同源调用摄像头、GPS 和麦克风，同时禁止第三方 iframe 滥用）

### 5.2 手机 4G/5G 外场 `/worker` 实测验收

使用一台未连接办公 Wi-Fi、处于**手机 4G/5G 移动网络**下的 Android（Chrome）或 iOS（Safari）手机：

1. 在管理后台 `https://collect.example.org/` 使用 `CROWDOS_ADMIN_USERNAME` 登录，点击 **`📱 扫码加入`**；
2. 手机直接扫描二维码打开 `https://collect.example.org/worker`——由于已签发受信任的 Let's Encrypt 正式证书，**零证书告警**；
3. 输入昵称与 `CROWDOS_WORKER_INVITE_CODE` 完成采集员注册，确认顶部出现工人徽章；
4. 在任务卡片中测试 **现场拍照上传**（验证浏览器弹出摄像头权限并成功经由 MinIO S3 落盘）与 **开启连续 GPS 上报**（验证定位权限正常、控制台地图实时刷新轨迹点）；
5. 可选：点击浏览器「添加到主屏幕（Add to Home Screen）」验证离线 PWA 壳加载与弱网提交队列同步。

### 5.3 验证 `/actuator/prometheus` 与导入 Grafana 仪表盘

1. 在 VPS 本机验证 Spring Boot Actuator 与自定义业务指标：

```bash
# 健康检查
curl -fsS http://127.0.0.1:8080/actuator/health

# 检查 CrowdOS 核心 Prometheus 指标（tasks / participants / submissions / rate_limited）
curl -fsS http://127.0.0.1:8080/actuator/prometheus | grep -E '^crowdos_(tasks|participants|submissions|uptime|rate_limited)'
```

2. 通过第 2.3 节的 SSH 隧道打开本地浏览器：
   - **Prometheus**：访问 `http://127.0.0.1:9090/targets`，确认 `crowdos-server` target 状态为 **`UP`**（抓取路径 `crowdos-server:8080/actuator/prometheus`）。
   - **Grafana**：访问 `http://127.0.0.1:3000`（首次默认账号 `admin` / `admin`，**登录后立即修改密码**）：
     1. 进入 **Connections → Data sources → Add data source → Prometheus**，URL 填写 `http://prometheus:9090`，点击 **Save & test**；
     2. 进入 **Dashboards → New → Import**，点击 **Upload dashboard JSON file**，上传仓库内置的 **`deploy/grafana/crowdos-dashboard.json`**；
     3. 选择刚刚创建的 Prometheus 数据源并保存，即可实时查看任务总量、活跃采集员、提交吞吐、HTTP P95 延迟、JVM 堆内存与限流触发次数 (`crowdos_rate_limited_total`)。

---

## 6. 自动化每日备份（Cron）与灾难恢复演练

CrowdOS `v1.7.0` 内置跨平台备份与安全恢复工具（Linux/macOS：`scripts/backup-crowdos.sh` & `scripts/restore-crowdos.sh`；Windows：`scripts/backup-crowdos.ps1` & `scripts/restore-crowdos.ps1`），自动生成带逐文件 SHA-256 校验清单的 `BACKUP_MANIFEST.json` 与 `.sha256` 伴随文件，并按保留份数自动清理旧归档。

### 6.1 配置每日凌晨 `cron` 自动备份（保留 14 天）

```bash
chmod +x /opt/crowdos/scripts/backup-crowdos.sh /opt/crowdos/scripts/restore-crowdos.sh
mkdir -p /opt/crowdos/backups /var/log/crowdos
```

**场景 A：嵌入式 H2 + 本地 `media/` 模式**

执行 `crontab -e`，添加每日 UTC 02:00（北京时间 10:00，可按需调整）自动备份，保留最近 **14** 份归档：

```cron
0 2 * * * cd /opt/crowdos && ./scripts/backup-crowdos.sh --data-dir /opt/crowdos/crowdos-runtime-data --output-dir /opt/crowdos/backups --retain 14 >> /var/log/crowdos/backup.log 2>&1
```

**场景 B：PostgreSQL 模式（同步 `pg_dump` 逻辑备份）**

若 PostgreSQL 仅运行在 Docker 内网，可通过 `docker exec` 或本机映射端口配合 `--pg-url` 将 SQL 备份一起打入归档包（建议创建一个最小包装脚本 `/opt/crowdos/scripts/run-daily-backup.sh` 读取 `.env`，避免把数据库密码硬编码在 crontab 命令行中）：

```bash
# 示例：当 PostgreSQL 暴露在 127.0.0.1:5432 时，一次打包运行时目录 + PostgreSQL pg_dump
source /opt/crowdos/.env
/opt/crowdos/scripts/backup-crowdos.sh \
  --data-dir /opt/crowdos/crowdos-runtime-data \
  --output-dir /opt/crowdos/backups \
  --retain 14 \
  --pg-url "postgresql://${CROWDOS_DB_USERNAME}:${CROWDOS_DB_PASSWORD}@127.0.0.1:5432/${POSTGRES_DB:-crowdos}"
```

> **异地容灾建议**：强烈建议在备份脚本完成后通过 `rclone copy /opt/crowdos/backups remote:crowdos-offsite-backups` 将 `.tar.gz` 与 `.sha256` 同步至异地对象存储（如阿里云 OSS / Backblaze B2 / 另一台备份机），同时对 MinIO 的 `minio_data` 卷配置镜像同步。

### 6.2 定期灾难恢复演练（Dry-Run 预检与完整恢复）

**第一步：每月执行一次无损 Dry-Run 演练**（验证归档 `.sha256` 与 `BACKUP_MANIFEST.json` 全部文件完整性，**绝不修改**线上数据目录）：

```bash
LATEST_BACKUP=$(ls -1t /opt/crowdos/backups/crowdos-backup-*.tar.gz | head -n 1)
/opt/crowdos/scripts/restore-crowdos.sh --archive "$LATEST_BACKUP" --data-dir /opt/crowdos/crowdos-runtime-data --dry-run
```

**第二步：真正发生故障时的安全恢复流程**：

```bash
cd /opt/crowdos

# 1. 必须先停止 crowdos-server，防止 H2 文件锁或并发写入破坏恢复数据
docker compose stop crowdos-server

# 2. 执行校验恢复（脚本会自动把旧数据移至 crowdos-runtime-data.pre-restore-<UTC时间> 防误操作）
./scripts/restore-crowdos.sh --archive "$LATEST_BACKUP" --data-dir /opt/crowdos/crowdos-runtime-data

# 3. 若归档包含 postgres-dump.sql（PostgreSQL 模式），按提示导入 SQL：
#    docker compose exec -T postgres psql -U crowdos -d crowdos < ./crowdos-runtime-data/postgres-dump.sql

# 4. 重新启动并验收健康状态
docker compose start crowdos-server
curl -fsS https://collect.example.org/api/v1/system/health

# 5. 确认业务数据无误后，清理历史安全备份目录（例如 crowdos-runtime-data.pre-restore-*）
```

---

## 7. 平滑小版本升级清单（Minor Upgrade Checklist）

从 `v1.7.0` 升级至后续小版本（例如 `v1.7.1` / `v1.7.2`）时，CrowdOS 服务端内置幂等数据库迁移引擎（`JdbcSchemaMigrator`，Schema v7+），启动时会自动完成增量表结构迁移，按以下步骤操作即可将服务中断压缩在数秒内：

1. **升级前强制快照备份**：
   ```bash
   cd /opt/crowdos
   ./scripts/backup-crowdos.sh --data-dir ./crowdos-runtime-data --output-dir ./backups --retain 14
   ```
2. **核对新版本 Release Notes 与 `.env.example` 变更**：
   ```bash
   git fetch --tags origin
   git diff v1.7.0..v1.7.1 -- .env.example docker-compose.yml
   ```
3. **拉取最新镜像并滚动重建 `crowdos-server`**（Docker Compose 仅重建变更镜像对应的容器，PostgreSQL、MinIO、Caddy、Prometheus/Grafana 保持运行不断线）：
   ```bash
   docker compose --profile https --profile postgres --profile minio --profile monitoring pull
   docker compose --profile https --profile postgres --profile minio --profile monitoring up -d
   ```
4. **观测自动 Schema 迁移日志与健康探测**：
   ```bash
   docker compose logs --tail=100 -f crowdos-server
   curl -fsS https://collect.example.org/api/v1/system/health
   curl -fsS http://127.0.0.1:8080/actuator/health
   ```
5. **异常秒级回滚**：
   - 将镜像标签回退至上一版本（如 `:1.7.0`）并执行 `docker compose up -d`；
   - 如涉及数据回退，执行第 6.2 节的 `scripts/restore-crowdos.sh` 恢复升级前备份包。

---

## 8. 生产常见故障速查（Troubleshooting）

| 现象 | 常见原因 | 排查与修复方案 |
| :--- | :--- | :--- |
| Caddy 启动后 HTTPS 证书一直签发失败 | 云安全组未放行 TCP `80`，或 DNS A 记录未生效 / 被 CDN 代理拦截 | 检查 `dig +short A <域名>` 是否返回本机 IP；放行安全组 TCP 80/443；查看 `docker compose logs caddy` |
| 手机在校园/公司 Wi-Fi 集中提交时出现 HTTP `429 Too Many Requests` | 多台终端共享同一 NAT 公网 IP 触发了每分钟限流桶 | 检查响应头 `X-RateLimit-Limit` / `Retry-After` 及 Grafana `crowdos_rate_limited_total`；适当调高 `.env` 中 `CROWDOS_API_RATE_LIMIT_RPM` 与 `CROWDOS_UPLOAD_RATE_LIMIT_RPM` 后执行 `docker compose up -d` |
| 拍照上传报错 `S3 bucket not found` | 首次启动 `--profile minio` 尚未初始化存储桶 | 执行第 4.2 节的 `mc mb` 命令创建 `CROWDOS_MEDIA_S3_BUCKET` 同名 Bucket |
| 2C4G 主机在高并发下出现 `OOMKilled` (`exit 137`) | JVM 默认 75% RAM 与 PostgreSQL/MinIO/Grafana 叠加超出 4 GB | 按第 2.1 节开启 2 GB Swap，并在 `.env` 中显式设置 `JAVA_OPTS=-Xms512m -Xmx1280m -XX:+UseG1GC` |
| Prometheus 目标显示 `DOWN` | `crowdos-server` 尚在启动中或网络名称不匹配 | 检查 `docker compose ps` 中 `crowdos-server` 是否 `healthy`，并在容器内验证 `curl http://crowdos-server:8080/actuator/prometheus` |
