# Diary Android · 离线日记与待办

用文字和照片记录日常，在历史页回看日记，把接下来要做的事放进待办。日记和待办保存在本机，断网时仍可查看和编辑。配置[配套服务端](https://github.com/WeiYu53111/diary-server)后，可以在多台设备间同步。

[稳定版 v0.3](https://github.com/WeiYu53111/diary-android/tree/v0.3) · [连接本地 Docker](https://github.com/WeiYu53111/diary-server/blob/main/docs/android-local-docker.md) · [同步与恢复指南](https://github.com/WeiYu53111/diary-server/blob/main/docs/diary-sync.md)

| 你想做什么 | 从哪里开始 |
| --- | --- |
| 第一次构建 App | [配置开发环境](#配置开发环境) |
| 连接自己的服务器 | [登录与联调](#登录与联调) |
| 新手机离线恢复 | [导出与换机](#导出与换机) |
| 找回旧版个人 ZIP 或年度 JSON | [选择恢复入口](#选择恢复入口) |

## 配置开发环境

使用 Android Studio 打开仓库根目录，选择 JDK 17 运行 Gradle，安装 Android SDK Platform 35。设备最低支持 Android 9（API 28）。构建参数见 [app/build.gradle.kts](app/build.gradle.kts)。

1. 如果还没有 `local.properties`，在仓库根目录执行以下命令。Android Studio 已创建该文件时，保留原有的 `sdk.dir`，参照[模板](local.properties.template)补齐配置。

   ```bash
   test -f local.properties || cp local.properties.template local.properties
   ```

2. 按实际环境填写以下属性。示例路径需要替换，服务地址只写协议、主机和端口。

   ```properties
   sdk.dir=/path/to/your/android/sdk
   api.debug.url=http://10.0.2.2:7080
   api.release.url=https://api.example.com
   ```

3. 同步 Gradle，选择 Debug 构建，在 Android Studio 中运行。也可在项目根目录执行以下命令。安装前先启动模拟器或连接已授权的测试机。

   ```bash
   ./gradlew :app:assembleDebug
   ./gradlew :app:installDebug
   ```

Debug 包输出到 `app/build/outputs/apk/debug/app-debug.apk`。配置会在构建时写入 App，修改后需要重新构建并安装。不要提交 `local.properties`。

## 离线开始

全新安装点「直接开始记录」即可写日记、查看历史、管理待办，无需服务器或网络。卸载前请从「设置 → 本机备份与恢复」导出 ZIP。需要同步时，选择「历史 → 同步管理 → 连接我的服务器」，输入地址并点「测试连接」，配对后核对地址、账号和两端数据，再点「预览并启用同步 → 确认合并」。只完成配对不会自动上传离线空间里的记录。

日记、历史、待办页顶部的齿轮都可以打开「设置」。本机存储显示当前空间的日记、未删除待办和草稿数量。可直接查看最近的快照、离线导入或导出 ZIP，在「隐私与安全」查看数据保存说明。

「服务器同步」用于配对、合并和处理冲突。配对后可进入「服务器备份与恢复」，联网下载服务器个人备份或导入旧版文件。该入口和本机 ZIP 恢复使用不同的文件格式。

## 登录与联调

1. 按[设备授权与升级指南](https://github.com/WeiYu53111/diary-server/blob/main/docs/android-auth.md)准备服务端。v0.3 用户保持原服务地址与服务器端账号标识，先备份再原地升级。新版不再读取 `dev.open.id` 或 `prod.open.id`。
2. 在服务器仓库执行 `python3 scripts/device.py pair`，记录设备编号，在 App 登录页粘贴一次性配对码。已登录设备在「历史 → 同步管理」配对。每台设备单独生成一个码，10 分钟内有效。
3. 配对后设备凭据由 Android Keystore 密钥加密保存。初始授权 90 天，剩余 30 天内的有效请求（含后台同步）会自动续至 90 天。超期或撤销后仍可离线使用，重新配对保留原本机数据。丢失手机可在服务器执行 `python3 scripts/device.py list` 核对编号，用 `python3 scripts/device.py revoke 编号` 撤销。撤销不会擦除手机上的本机内容。

| 访问位置 | 默认或示例地址 |
| --- | --- |
| 运行 Docker 的电脑 | `http://127.0.0.1:7080` |
| Android Studio 模拟器 | `http://10.0.2.2:7080` |
| 同一 Wi-Fi 下的真机 | `http://192.168.0.102:7080`，替换为电脑的局域网 IP |

- 设备上的 `localhost` 指向设备自身。修改过服务端 `SERVER_PORT` 时同步修改 URL 中的端口。
- [网络配置](app/src/main/res/xml/network_security_config.xml)已允许模拟器地址使用 HTTP。真机遇到 `CLEARTEXT` 错误时，按[联调指南](https://github.com/WeiYu53111/diary-server/blob/main/docs/android-local-docker.md)仅在 Debug 配置中放行对应主机。正式服务使用 HTTPS。
- 在设备浏览器打开服务地址下的 `/api/db/diary/list`，未登录时返回 401 表示已到达认证入口。App 登录后仍返回 401 时，核对授权状态并在同步管理中重新配对。
- 本机空间有独立的 UUID。在 App 内指定的服务器地址独立于构建默认值。旧版迁移遇到地址不一致时暂停同步。正式版只接受 HTTPS。
- 更换服务器前先同步并下载原图，导出 ZIP。从「历史 → 同步管理 → 解除绑定或更换服务器」备份并解绑，再连接新地址并预览合并。预览按记录 ID 比对，照片按引用计数。确认前如数据变化需重新预览。草稿不上传。
- 解绑保留本机内容和服务器数据，清除旧同步进度及待删除指令。未下载的照片无法迁移。离线解绑后请在原服务器手动撤销旧设备。恢复旧绑定的快照后同步保持暂停。

## 本机身份与升级

- 从 v0.3 首次升级请保持原服务地址，使用同一签名覆盖安装。新版保留原 Room 分区、照片与快照目录，并将本机空间和服务端账号分开管理。不要清除旧应用数据。
- 新装直接记录、离线导入、配对共用同一空间。纯本地模式不调度服务器同步，自动快照仍然可用。删除从未发送的新日记不会向服务器发送删除指令。
- 多个旧空间不会自动合并。首次升级若有多个旧空间，请先确认使用的是目标空间的原地址。详见[迁移规则](https://github.com/WeiYu53111/diary-server/blob/main/docs/diary-sync.md#本机身份与升级)。

## 离线使用与同步

首次从服务器拉取历史数据时，请联网登录，等篇数正确、原图下载完成后再断网。已有本机 ZIP 的新设备也可以直接离线恢复。

- **日记**保存时同时写入本机数据库和待同步状态，历史列表从本机分页读取。历史日记默认只读，点「编辑」才进入编辑页。停笔约 5 秒静默保存草稿，连续输入时约每 30 秒保存一次，离开页面或添加照片时及时保存。草稿仅在本机，点「保存」后才更新日记正文。
- **待办**支持离线新增、编辑、完成、延期和批量处理。使用 AI 建议时，服务器会将所选日记的日期和正文发给配置的 AI 服务，确认后才创建待办。
- **同步**在保存、刷新或恢复联网时触发，也有后台重试。在「历史 → 同步管理」查看待上传记录、缺失照片和同步错误，或限制为仅非计费网络。
- **冲突**先点「比较版本」。需要保留两份时选「另存本机副本」。采用服务器版本会放弃该条未上传的修改。

## 导出与换机

1. 旧手机打开「设置 → 本机备份与恢复」，点「立即备份」，核对日记、待办、草稿和缺图提示，再点「导出」。
2. 将 ZIP 安全传到新手机。首次安装可在登录页选择「离线导入 ZIP」，无需联网。已有账号从「本机备份与恢复」进入。
3. 核对预览中的日期、数量和账号。默认合并跳过重复内容，冲突另存副本。已登录时也可选择完整恢复，确认后先生成保护快照，再替换当前账号的本机数据。
4. 检查历史、草稿和照片。**导入后服务器同步保持暂停**，联网也不会自动上传。确认目标账号和服务器正确后，到「历史 → 同步管理」完成配对，再点「预览并启用同步 → 确认合并」。

本机快照随卸载或清除应用数据一起删除。导出的 **ZIP 未加密**，请保存在受保护的位置。只导入可信来源的本机快照（schema 2），缺失的原图无法从 ZIP 恢复。核对完成前保留旧手机和原始备份。

## 选择恢复入口

| 手里的备份 | 恢复方式 |
| --- | --- |
| 当前手机私有目录里的自动或手动快照 | 「本机备份与恢复 → 恢复」，原有待修改和待删除操作会重新进入同步队列 |
| 从本机快照导出的 ZIP | 「离线导入 ZIP」，可跨设备恢复，旧设备的删除队列不会导入 |
| 服务器个人 ZIP、原文件名为 `账号-年份.json` 的年度文件 | 「设置 → 服务器备份与恢复 → 恢复历史日记」，联网发送至当前服务器进行预览，见[旧版恢复指南](https://github.com/WeiYu53111/diary-server/blob/main/docs/diary-restore.md) |
| 服务器全量包、数据库转储 | 由服务端管理员处理，手机端无法直接导入 |

## 代码与测试

界面使用 Kotlin 和 Jetpack Compose，日记、待办及同步队列共用 Room 数据库。

| 代码入口 | 职责 |
| --- | --- |
| [ui/screen](app/src/main/java/com/wy/diary/ui/screen) · [viewmodel](app/src/main/java/com/wy/diary/viewmodel) | 页面、交互与状态 |
| [AppDatabase](app/src/main/java/com/wy/diary/sync/AppDatabase.kt) · [JournalStore](app/src/main/java/com/wy/diary/sync/JournalStore.kt) | 数据库迁移、账号隔离和本机读写 |
| [JournalSync](app/src/main/java/com/wy/diary/sync/JournalSync.kt) · [TodoSyncHandler](app/src/main/java/com/wy/diary/sync/TodoSyncHandler.kt) | 日记与待办的上传、拉取及版本处理 |
| [LocalSnapshots](app/src/main/java/com/wy/diary/sync/LocalSnapshots.kt) · [ArchiveImport](app/src/main/java/com/wy/diary/sync/ArchiveImport.kt) | 本机快照和跨设备导入 |

在仓库根目录运行单元测试。设备测试请使用独立模拟器或测试机。

```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.wy.diary.LocalSnapshotsTest
```

手动验收时，在测试账号断网写一篇带照片的日记和一条待办，重新打开 App 确认内容仍在。恢复联网后检查同步队列，再用另一台设备核对正文、原图和待办状态。
