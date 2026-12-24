# Amethyst 快速联机 · ARM64 V3 测试版

在游戏内打开启动器侧栏的「快速联机」。房主点「创建房间」，回到存档并在暂停菜单中选择「对局域网开放」。也可以先开放再创建。再次打开快速联机，复制 U/ 邀请码。房客点「加入房间」，粘贴邀请码。连接后打开 Minecraft 的多人游戏页面，刷新并选择陶瓦联机大厅。

双方应使用兼容的 Java 版、游戏模组和不同的玩家名。可与支持 Scaffolding 邀请码的 FCL 和 HMCL 互连。这里不处理旧版房间码、账号认证或模组同步。邀请码包含组网凭据，只分享给信任的朋友。

## 最近连接

V3 会在房客连接成功且 Minecraft 端口验证通过后，将邀请码、房间名和最近连接时间保存在应用私有目录中，排除在 Android 自动备份之外。创建房间、连接失败或验证前取消都不会新增记录。升级后需要先用原邀请码成功加入一次。

断开联机后打开「快速联机」，点击房间名即可重新加入。重复连接同一邀请码会置顶并保留自定义名称。点右侧「管理」可以重命名或确认删除，操作只影响本机。删除记录后需重新输入邀请码，房主更换邀请码后也需要重新加入。

## 运行方式

- 需要 ARM64 和 Android 8 或更高版本。从 V2 起，在游戏进程中使用 EasyTier 的 NoTun 模式。无需 VPN 授权，也不会创建系统网卡、更改路由或关闭现有 VPN。其他 VPN 的路由和 DNS 策略仍会影响陶瓦对外联网。可将启动器加入现有 VPN 的应用直连列表做对照。
- 房主用原有的 LAN 广播发现游戏端口。房客通过用户态端口转发连接房主的 Scaffolding 服务和游戏端口。收到 guest-ok 后，启动器在本机转发端口验证 Minecraft 的响应，再提示已连接。返回游戏保留会话，断开联机或退出游戏时释放。
- 沿用四个节点入口、网络身份、握手、玩家心跳和大厅广播。使用纯 P2P 模式，未部署中继。保留 V1 的立即首试，计时从点击创建或加入开始，房主等待世界开放的时间也计入。
- 建议在已打开其他 VPN 的真机上分别与 FCL、HMCL 互换房主，确认无授权弹窗、原 VPN 保持连接、可以进世界和重连。模拟验证无法覆盖跨网 NAT 穿透、完整客户端 UI、模组特有的 UDP 端口或实际手机 VPN 策略。

## 核心依赖与构建

[Terracotta 050b551](https://github.com/burningtnt/Terracotta/tree/050b5512f7789008042284dac95277fa2c132c14) 来自 burningtnt 和项目贡献者，使用 AGPL-3.0-or-later。修改版的 Android 绑定及核心变更按同一许可提供。APK 的 assets/licenses 目录包含原文和来源。EasyTier 采用陶瓦上游的内嵌版本。

Android Gradle 构建沿用仓库已有的依赖、子模块和 NDK 配置。新增的 prepareRoomCore 任务需要 Python 3 及访问 GitHub 的能力。它从 [FCL 固定提交](https://github.com/FCL-Team/FoldCraftLauncher/tree/c3080bb0f4df0207ef95754a6e850d160759d513) 获取 ARM64 库，校验完整 SHA-256 和目标指令后生成 JNI 输入。任何版本变化均会中止准备步骤。更换库时需要重新构建和测试，禁止将这些地址套用到其他版本。

quick-join.patch 给出对应的 Rust 源码改动，可在 Terracotta 050b551 上用 git apply 应用。APK 使用 prepare.py 的确定性 ARM64 修改，未重编整个 Rust 依赖树。二进制跳过 Android TUN 回调线程和请求入队，保留只读的地址轮询。源码补丁省去了整个不再需要的轮询任务。准备阶段首次即检查 EasyTier API，未就绪时沿用 500 ms 重试。房主发现和握手也立即尝试，失败后每 1.5 秒重试，分别保留 15 秒和 240 秒的休眠预算。请求本身耗时另计。保留原有心跳、广播和超时处理。

在已经下载了固定版本库的情况下可离线验证。下面的测试需要 Python、Unicorn 2、支持 Rust 2024 的 rustc 和 JDK。两个源码目录分别为陶瓦 050b551 和 v0.4.2。

```sh
python3 scripts/terracotta/prepare.py /tmp/quick.so /path/to/original/libterracotta.so
python3 scripts/terracotta/test_timing.py /tmp/quick.so
python3 scripts/terracotta/test_apk.py /path/to/arm64.apk
python3 scripts/terracotta/test_codes.py /path/to/Terracotta-050b551 /path/to/Terracotta-0.4.2
```

## V2 本地验证范围

从签名后的 APK 提取 ARM64 核心，用 QEMU、Android 运行库及最小 JNI 测试程序运行。测试程序只为模拟环境选择回环组播接口，向房客提供房主的本地 EasyTier 节点，用模拟 Minecraft 服务响应探测和回显数据。这些测试设置不随 APK 分发。

- 与 FCL 固定版本的原始 ARM64 核心互换房主。测试中原始核心的 Android VPN 回调由测试程序拒绝，V2 没有调用该回调。
- 用 Terracotta 0.4.2 Linux 桌面程序的 --hmcl 模式加入 V2 房间，反向使用 0.4.2 ARM64 核心开房、V2 加入。
- 以上测试检查房间握手、游戏端口探测、双向 TCP 数据、双方成员列表和返回等待状态。另用两版上游 Rust 代码交叉验证 4096 组邀请码及对应网络名称和密钥。
