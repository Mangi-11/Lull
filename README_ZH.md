# Lull

[English](README.md) &nbsp;&nbsp;|&nbsp;&nbsp; 简体中文

Lull 是一个用于 X（Twitter）Android 应用的 Xposed 模块，提供广告过滤与双语翻译增强。

## 功能

- 过滤新版 URT 时间线中的推广推文、推广用户、推广趋势、Premium 升级提示、探索页/RTB 推广内容和推荐关注模块。
- 隐藏 Google 原生广告 View（仅在目标应用包含 `NativeAdView` 时生效）。
- 隐藏首页顶栏的 Premium“升级”入口。
- 本地放行 Premium UI gate（仅影响本地 UI，不代表真实订阅或服务端权益）。
- Grok 翻译双语对照：开启后显示“译文 + 原文”，关闭后放行官方默认显示。
- 在官方 Grok 翻译底部弹窗中添加 `双语对照` 开关。
- 双语对照开启时，将翻译状态栏 action 文案修正为 `隐藏翻译`；关闭时恢复官方 `显示原文`。

*更多功能持续开发中。*

## 支持版本

- Android：8.1 及以上，最低 SDK 27。
- Xposed 框架：支持 libxposed API 102。

## 适配新版本 / 许愿编程

如果尚未适配你当前的 X 版本，或想添加新功能，可借助 Coding Agent 本地自行适配：

1. 克隆本仓库并在 Coding Agent 中打开。
2. 通过 ADB 连接设备，为 ADB 开启 Root 权限。
3. 发送「我已连接真机，请查看 LSPosed 日志并适配当前 X 版本」，或直接描述想要的新功能。
