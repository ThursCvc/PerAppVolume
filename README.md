# PerAppVolume / 音量控制

基于 Miuix 的 LSPosed 模块，用于为不同应用设置进入时的媒体音量。

## 系统要求

- Android 13 及以上
- LSPosed / Vector，API 101 及以上
- 推荐 LSPosed 2.2.1 / API 102

## 激活模式

支持两种激活模式，首页激活卡片会自动显示当前模式：

1. **系统框架模式（推荐）**：在 LSPosed / Vector 作用域中勾选 **系统框架（system）** 并重启手机。无需给目标应用逐个勾选作用域，也无需目标应用具备 `MODIFY_AUDIO_SETTINGS` 权限，响应更快。
2. **应用作用域模式**：未勾选系统框架时自动切换为此模式，在 LSPosed / Vector 中勾选需要控制的目标应用后即可使用。

## 安装与使用

1. 安装 APK。
2. 在 LSPosed / Vector 中启用 **音量控制**。
3. 勾选 **系统框架（system）** 并重启手机（或改用应用作用域模式逐个勾选目标应用）。
4. 打开“音量控制”，进入“音量配置”添加应用并设置音量。

## 构建环境

- JDK 21
- Android SDK Platform 37.2
- Build-Tools 37.0.0
- Gradle 9.9.2
- AGP 9.5.2
- Kotlin 2.4.21

构建：

```bash
./gradlew assembleRelease
```

产物：

```text
app/build/outputs/apk/release/app-release.apk
```

## 参考

- Miuix: <https://github.com/compose-miuix-ui/miuix>
- LSPosed: <https://github.com/LSPosed/LSPosed>
- KernelSU: <https://github.com/tiann/KernelSU>
- AndroidLiquidGlass: <https://github.com/Kyant0/AndroidLiquidGlass>

## License

[Apache-2.0](LICENSE)
