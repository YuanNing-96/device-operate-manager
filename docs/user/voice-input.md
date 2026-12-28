# 可选功能：DSH 语音输入环境

DSH 语音输入环境把 Android 手机作为 Linux 主机的麦克风：手机上的 AndroidMic 采集语音并传到主机，主机通过 PipeWire 创建虚拟输入设备，供其他应用选择录音来源。

1.0.0 仓库**不随附**相关私有能力包；具备包后，可由管理员在“能力”页上传、发布并授权给目标设备。AndroidMic 和 VoiceBox 始终是独立 App/服务，不会被合并进 DOM APK，也不会由 DOM 自动启动 VoiceBox。

## 使用条件

- 目标 Linux 主机已安装 AndroidMic（AppImage 或等价安装方式），且能够运行 PipeWire/PulseAudio。
- 主机上的用户图形会话已启动；申请权限时的目标是固定桌面用户，相关路径由能力包内部配置。
- 已上传并授权 `dsh.voice.input.environment.start` 与 `dsh.voice.input.environment.stopclean`。
- 手机与主机在同一局域网；AndroidMic 使用 TCP 模式，端口默认 54345。

## 启动

1. 在 DSH 中发起 `dsh.voice.input.environment.start` 操作。
2. 在 Web/Android 审批通过。能力会：
   - 清理之前残留的 AndroidMic 虚拟输入；
   - 创建 `androidmic_sink` 和 `androidmic_source`，暂时切换默认输入源；
   - 启动本机 AndroidMic，并等待 TCP 54345 监听；
   - 返回 `sessionId`、主机名、端口、sink/source 和进程 PID。
3. 打开手机 AndroidMic，选择 TCP，连接主机地址和 54345 端口。
4. 在需要使用麦克风的应用中选择 `AndroidMic` 对应的虚拟输入。

## 停止并清理

在 DSH 中发起 `dsh.voice.input.environment.stopclean` 操作并审批：

- 停止本次启动的 AndroidMic；
- 卸载本次创建的虚拟输入设备；
- 恢复启动前的默认输入源和 AndroidMic 的 `auto_connect` 配置；
- 删除会话状态；再次执行返回“已清理”。

`stopclean` 不会停止 VoiceBox。清理是幂等的；如果启动在中途失败，能力会回滚本次修改。

## 安全与限制

- 两个能力都标记为 `requiresSudo=true`、`mutatesState=true`、`sandbox=false`，必须经人工审批。
- 目标用户、端口和设备名由能力包固定，调用方不能传入自定义用户或命令。
- 语音输入需要主机端音频服务和手机端 App 同时可用；DOM 只控制本机的虚拟输入设备和 AndroidMic 进程。
