# 省心购物 NAS 部署

将 docker-compose.yml 放到 NAS 的 `/var/lib/compose/shengxin/`，首次部署先在该目录执行 `mkdir -m 700 data`。配置只绑定本机的 tailnet 和局域网地址，换机器时先替换这两个地址。

在同目录准备权限为 600 的 `secrets.env`，只写入 `OPENAI_API_KEY` 一项。留空文件时其他功能可用，AI 补查返回 503。仅补查客户端通过宿主机 7890 端口出网。不要把密钥或展开后的 Compose 配置写进日志或仓库。

将样例中的 `${SERVER_TAG:?请指定已发布的 sha 镜像标签}` 换成已发布的固定标签，或在同目录 `.env` 里设置 `SERVER_TAG=sha-提交前七位`。首次启动和升级都执行以下命令。

```sh
docker compose pull server
docker compose up -d server
curl -fsS --retry 5 --retry-connrefused http://100.100.246.29:18330/api/v1/healthz
```

确认返回的 version 与目标提交一致。镜像限制 Java 堆为 256 MiB，容器上限为 512 MiB，Watchtower 不自动升级此服务。

数据库在 `/var/lib/compose/shengxin/data/shengxin.db`。服务每天在同目录的 `backups/` 下生成快照，保留最近 7 份。快照和数据库在同一台 NAS，无法防范整机损坏。

品牌图标放在 `data/icons/`，文件名仅用小写字母、数字和短横线，后缀为 `.png`。商品主图按家庭存入 `data/media/`。数据库快照不含图片。
