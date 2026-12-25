# 省心购物 NAS 部署

将 docker-compose.yml 放到 NAS 的 `/var/lib/compose/shengxin/`，首次部署先在该目录执行 `mkdir -m 700 data`。配置只绑定本机的 tailnet 和局域网地址，换机器时先替换这两个地址。

升级时在该目录把镜像标签改为已发布的固定版本（如 `sha-a05ac7f`），再执行以下命令。首次启动也用这组命令。

```sh
docker compose pull server
docker compose up -d server
curl -fsS --retry 5 --retry-connrefused http://100.100.246.29:18330/api/v1/healthz
```

确认返回的 version 与目标提交一致。镜像限制 Java 堆为 256 MiB，容器上限为 512 MiB，Watchtower 不自动升级此服务。

数据库在 `/var/lib/compose/shengxin/data/shengxin.db`。服务每天在同目录的 `backups/` 下生成快照，保留最近 7 份。快照和数据库在同一台 NAS，无法防范整机损坏。
