# DOM Avalonia 审批客户端（骨架）

目标：手机 + 桌面共用的 .NET / Avalonia 客户端，用于审批 SSH 申请、查看设备与执行白名单操作。
当前只放置了一个可直接扩展的 Avalonia 12.2.2 / .NET 10 桌面骨架；手机（Android）头与
M3/M4 的 TOTP、会话控制、远程操作随后续里程碑接入。

## 构建

```bash
cd client
dotnet build DomClient.sln
dotnet run --project DomClient
```

需要 .NET 10 SDK（Avalonia 12.2.2 当前包目标为 net10.0 / net8.0）。
2026-12-21 夜班已在项目内 `.tools/dotnet` 安装 10.0.405 并验证：

```text
dotnet build client/DomClient.sln -c Debug  → 成功（0 warning / 0 error）
DISPLAY=:99 dotnet run --project client/DomClient --no-build → 窗口成功启动
```

运行验证使用了无头 Xvfb（DISPLAY=:99），没有接入真实 API；审批功能仍在后续里程碑。

注：Avalonia 12.x 没有发布 `Avalonia.Diagnostics` 12.2.2，因此 csproj 不引用该调试包。
