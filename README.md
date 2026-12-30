# ToDo-MiuiX

「待办」Android 重制版。基于 Kotlin、Jetpack Compose 和 [MiuiX](https://github.com/compose-miuix-ui/miuix) 0.9.5-rc07。

## V3.0.0-beta4 预发布版

- 新建与详情使用 MiuiX 表单和偏好组件。预发布更新通过本仓库 main 分支的 `updates.json` 与 GitHub Releases 分发。

- 默认 HyperOS 4，通过设置中的「界面风格」切换 HyperOS 3，背景模糊与平滑圆角独立控制。
- 手机使用四项底部导航，待办页右上角提供新建入口，待办、日历和分组页的搜索栏随内容滚动，宽屏使用侧栏，待办和详情可同时显示。
- 保留原有数据库、提醒、专注计时及局域网同步逻辑。部分页面仍使用兼容的 Compose 和 Material 控件，迁移中。
- 正式签名包沿用应用 ID `cn.local.todo`。调试包使用 `cn.local.todo.debug`，和正式版数据独立。测试升级前请导出备份。

## 本地构建

使用 JDK 21 和 Android SDK Platform 37.2，最低支持 Android 10。通过 Android Studio 配置 SDK，或设置 ANDROID_HOME。

首次构建前请阅读并接受[小米 MiSans 许可协议](https://hyperos.mi.com/font/zh/download/)，运行下方第一条命令从小米下载并校验 MiSans VF。字体仅嵌入应用，遵循小米的单独许可，不纳入本仓库的 GPL 授权。

```powershell
.\prepare-misans.ps1
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug
```

调试安装包在 `app/build/outputs/apk/debug/`。发布签名为可选的本地配置，通过环境变量 TODO_SIGNING_PROPERTIES 指向仓库外部的签名配置。自行签名的 APK 无法覆盖官方签名版。

## 开源许可

本项目原创代码采用 [GNU GPL 第 3 版](LICENSE)（`GPL-3.0-only`）。第三方组件和资源保留各自的许可与版权声明，详见[第三方声明](THIRD_PARTY_NOTICES.md)。
