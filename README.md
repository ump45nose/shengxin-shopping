# 省心购物

家庭日用品白名单（安卓）。一个人把关，全家照着买：每样东西有证据原文、按真实规格算的单位价和好价线，买完记一笔就能推算补货。

- `core/`：单位价、囤/买/等、好价线、补货日等共用算法
- `app/`：安卓 App（Kotlin + Jetpack Compose）
- `server/`：自部署后端（Ktor + SQLite，Docker）
- `seed/`：预置证据卡数据

不做：登录购物账号、抓取电商页面、领券抢券、自动下单、联盟返佣。

## 阶段一构建

使用 JDK 21、Android SDK 35 和 Build Tools 34.0.0，设置好 `JAVA_HOME` 和 `ANDROID_HOME` 后在仓库根目录运行：

```sh
./gradlew core:test app:assembleDebug
```

当前 app 是无启动入口的空壳。Gradle Wrapper 固定为 8.11.1，Kotlin 2.0.21 和 Android Gradle Plugin 8.7.3 在版本目录中锁定。

## 算价约定

- 总金额用分，单位价、好价线和常价用元。显示时再保留两位。每百抽的总量返回实际抽数。
- 规格填每包含量，包数乘购买数量得到总包数。已明确每提几包时用 packsPerUnit 代替 packs。单瓶、单管等非纸品未填包数时按一份算。缺失价格返回 null，缺失规格不放入结果映射，按所选基准用 unitPrice 检查缺项。可疑字段需人工确认。
- priceLines 接收同一家庭、同一清单项的买入记录，按买入日期取近六笔，同日按修改时间排序。

## 本机截图评估

`core/tools/q3-eval /路径/runs/prevalidate/q3` 读取该目录的 labels.json 和 scripts/paddle-results.json。仅核对非空的标注，未标实付或单位价用「—」表示。规格列按字段计数，可疑列显示解析器要求复核的字段。请将样本、标注及识别原文留在仓库外。
