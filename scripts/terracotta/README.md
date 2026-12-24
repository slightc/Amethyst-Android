# Amethyst 快速联机 · ARM64 测试版

在游戏内打开启动器侧栏的「快速联机」。房主点「创建房间」，授权后回到存档并在暂停菜单中选择「对局域网开放」。也可以先开放再创建。再次打开快速联机，复制 U/ 邀请码。房客点「加入房间」，粘贴邀请码。连接后打开 Minecraft 的多人游戏页面，刷新并选择陶瓦联机大厅。

双方应使用兼容的 Java 版、游戏模组和不同的玩家名。可与支持 Scaffolding 邀请码的 FCL 和 HMCL 互连。这里不处理旧版房间码、账号认证或模组同步。邀请码包含组网凭据，只分享给信任的朋友。

## 运行方式

- 联机入口需要 ARM64 和 Android 8 或更高版本。VPN 与游戏共用 Android 的 game 进程。授权时会替换系统当前的 VPN。返回游戏保留会话，断开连接或退出游戏时释放会话。
- 使用陶瓦原有的 LAN 广播扫描、网络身份、玩家心跳、端口转发及大厅广播。沿用内置的四个节点入口和纯 P2P 模式。没有部署中继，也不会把邀请发送到新的短码服务。
- Android 绑定保留系统 DNS，等待 VPN 回调时让出 CPU。加入成功前复查本机游戏转发端口，避免上游多次检查失败后仍进入 guest-ok。显示耗时从取得 VPN 授权后开始，到联机就绪结束，包含组网和端口验证，不包含存档加载。
- 在可用 Android 环境分别以 FCL 和 HMCL 作为另一端测试双向开房。检查进世界、玩家名、离开后重新加入、取消授权、关闭世界和断开 VPN。协议向量与指令模拟测试无法验证实际 NAT 穿透或 Android 的 VPN 生命周期。

## 核心依赖与构建

[Terracotta 050b551](https://github.com/burningtnt/Terracotta/tree/050b5512f7789008042284dac95277fa2c132c14) 来自 burningtnt 和项目贡献者，使用 AGPL-3.0-or-later。修改版的 Android 绑定及核心变更按同一许可提供。APK 的 assets/licenses 目录包含原文和来源。EasyTier 采用陶瓦上游的内嵌版本。

Android Gradle 构建沿用仓库已有的依赖、子模块和 NDK 配置。新增的 prepareRoomCore 任务需要 Python 3 及访问 GitHub 的能力。它从 [FCL 固定提交](https://github.com/FCL-Team/FoldCraftLauncher/tree/c3080bb0f4df0207ef95754a6e850d160759d513) 获取 ARM64 库，校验完整 SHA-256 和目标指令后生成 JNI 输入。任何版本变化均会中止准备步骤。更换库时需要重新构建和测试，禁止将这些地址套用到其他版本。

quick-join.patch 给出对应的 Rust 源码改动，可在 Terracotta 050b551 上用 git apply 应用。APK 使用 prepare.py 的确定性 ARM64 修改，未重编整个 Rust 依赖树。准备阶段首次即检查 EasyTier API，未就绪时沿用 500 ms 重试。房主发现和握手也立即尝试，失败后每 1.5 秒重试，分别保留 15 秒和 240 秒的休眠预算。请求本身耗时另计。保留原有心跳、广播和超时处理。

在已经下载了固定版本库的情况下可离线验证。下面的测试需要 Python、Unicorn 2、支持 Rust 2024 的 rustc 和 JDK。两个源码目录分别为陶瓦 050b551 和 v0.4.2。

```sh
python3 scripts/terracotta/prepare.py /tmp/quick.so /path/to/original/libterracotta.so
python3 scripts/terracotta/test_timing.py /tmp/quick.so
python3 scripts/terracotta/test_codes.py /path/to/Terracotta-050b551 /path/to/Terracotta-0.4.2
```
