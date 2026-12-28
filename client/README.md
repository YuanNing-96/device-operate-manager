# DOM Avalonia 客户端

手机与桌面共用的 Avalonia 客户端。Android 是当前主要交付端；桌面端复用同一套登录、
待审批和通知设置界面。

## 功能

- 管理员登录，账号开启两步验证时追加 TOTP 验证码；
- 登录会话保存在本机，失效后回到登录页；
- 登录后通过认证 WebSocket 接收审批快照与增量（60 秒一次性 ticket、2 秒退避重连），
  不再轮询审批接口；显示设备、能力、参数、用途、警告和创建时间；
- 单次同意 / 拒绝，处理结果直接应用，同时由 WebSocket 事件校正列表与待审批数；
- Android 后台通知服务：通过 ntfy 只读 token 订阅审批主题，通知点击打开审批页；
- 通知连接读取超时 60 秒，异常、超时和网络恢复都会自动重连（ntfy 只负责后台系统通知）；
- 通知设置里手动填写 ntfy 地址、主题和只读 token；这些值只保存在本机，
  不写入 APK、仓库或构建配置。

## 目录

- `DomClient`：共享 Avalonia 界面、API 客户端、视图模型与平台接口；
- `DomClient.Android`：Android 壳，负责权限、SharedPreferences 和启动通知服务；
- `DomClient.Desktop`：桌面壳；
- `android-lib/ntfy-service`：Kotlin 前台订阅服务，输出 AAR；
- `Directory.Packages.props`：Avalonia 与 MVVM 包版本。

## 工具链

需要：

- .NET SDK 11，以及 Android workload；
- JDK 21（当前 Android workload 不接受系统默认的 JDK 27）；
- Android SDK；
- Gradle wrapper（已放在 `android-lib/`）。

在构建前设置项目内环境，不要修改全局 fish 环境：

```bash
export JAVA_HOME=/usr/lib/jvm/java-21-openjdk
export ANDROID_HOME="$HOME/Android/Sdk"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export PATH="$JAVA_HOME/bin:$PATH"
```

## 构建

先构建 Kotlin AAR：

```bash
cd android-lib
./gradlew :ntfy-service:assembleRelease --no-daemon --console=plain
cd ..
```

再构建 Android APK：

```bash
dotnet build DomClient.Android/DomClient.Android.csproj -c Debug
```

APK 输出：

```text
DomClient.Android/bin/Debug/net11.0-android/com.dom.client-Signed.apk
```

Debug APK 已嵌入程序集（`EmbedAssembliesIntoApk=true`、
`AndroidEnableFastDeployment=false`），可以单独复制到手机安装。

桌面端可用 `dotnet build DomClient.Desktop/DomClient.Desktop.csproj -c Debug` 构建。

## 首次使用

1. 在登录页填写服务器地址、用户名和密码；账号开启两步验证时再填 6 位验证码。
2. 登录后进入“通知设置”，填写 ntfy 地址、主题和**只读** token，再开启通知。
3. 通知服务开启后，保持系统通知权限；待审批到达时点击系统通知会打开审批页。

不要把 ntfy 发布 token 填进客户端；客户端只需要对审批主题的只读 token。

## 限制

- 当前 Android 端审批默认“同意一次”与“拒绝”；限时/永久同意仍在 Web 管理台操作。
- 通知服务依赖用户手动开启；不注册开机自启。
- 桌面端不提供后台系统通知。
