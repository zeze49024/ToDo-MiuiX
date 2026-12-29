# 项目开发约定

- 涉及 MiuiX 时先阅读并遵循 [miuix 技能](https://github.com/compose-miuix-ui/miuix-skills/tree/a19911e4ff3fbefd1a83840b27a90db757391ec8/skills/miuix)。按实际解析的 Android 依赖版本核对 API。
- 默认 HyperOS 4，支持切换 HyperOS 3。两种风格共享业务状态，分别验证明暗模式、窄屏、平板、大字号、返回与无障碍操作。
- 迁移时保留应用 ID、持久化数据格式和原有业务行为。禁止破坏性数据库回退。用测试数据验证覆盖升级。
- 只提交经审查的源码、资源与文档。密钥、签名配置、设备数据和个人路径不得提交。发布前确认版本号和更新日志，验证构建、签名及升级路径。
