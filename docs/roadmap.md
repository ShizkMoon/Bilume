# Bilume 后续计划

统计日期：2026-12-22。当前 HEAD 为 `51ae4aa`，工作区包含第三轮 Material 3 Expressive 界面完整化改动。本文按用户指令重排优先级：先完成整体界面与 MD3e 组件对齐，再处理测试、性能基准、登录/契约、发布与跨平台。

## 已完成

| 领域 | 状态 |
| --- | --- |
| Android 1.0 功能骨架 | 15 路由、首页/搜索/动态/视频/评论/弹幕/登录(扫码/密码/短信)/我的/设置/番剧/私信/历史/收藏/稍后再看；T26 写接口与极客验证仍为门禁占位 |
| UI 基线 | Material 3 Expressive 主题、五档宽度、ShortNavigationBar/NavigationRail、无边框 VideoCard、搜索胶囊、游客/已登录我的、设置 56dp 行与图标分组、视频操作条、SpeedSheet、TimelineSheet、Reduce Motion 150ms fade、焦点描边、键盘快捷键 |
| 本轮 UI 完整化 | NavDisplay sharedAxisX/predictive back 转场、BilumeSnackbarHost、响应式 Reduce Motion、骨架脉动、Wavy 进度、官方 BottomSheet shape/DragHandle、ToggleButton 替代 FilterChip、Login Tab 动效与统一 Dialog/Dropdown/输入框形状、Settings flexible 顶栏、Dynamic 图片查看器动效、Messages 气泡与输入栏、Bangumi 空态与标题 |
| 工具链 | Kotlin 2.5.0、AGP 9.5.3、Gradle 9.6.0、Compose BOM 2026.12.00、compileSdk 37.1、minSdk 26 |
| 验证 | 单测 92 suites / 780 tests 通过；lint 0 errors / 14 warnings；release unsigned APK 3,989,948 bytes（3.81 MB，15 MB 预算内）；dev APK 24,957,136 bytes；Baseline/Startup Profile 已生成（26,521 行） |

## P0：界面与 Material 3 Expressive 收口（当前优先）

| ID | 事项 | 验收 |
| --- | --- | --- |
| T27 | 逐屏视觉走查与组件校准：对照 Android-MD3-Knowledge 与 meticha/material-3-expressive-catalog，清理剩余非 MD3e 控件，统一字阶/形状/间距 | 每屏截图通过；无手写圆角/颜色；M3e 组件使用处无降级 |
| T28 | 动效与无障碍实测：Nav3 转场、predictive back、Reduce Motion 实时切换、键盘焦点、TalkBack、200% 字体 | 模拟器/真机录屏与读屏通过；无裁切/遮挡；减少动态效果下无位移 |
| T29 | 宽屏与横竖屏矩阵：600/840/1200/1600dp 及短高、手机横屏、平板竖屏；WideNavigationRail 展开/收起 | 两栏、列表/详情、空态、播放器在各宽度可用，无溢出 |
| T30 | 视觉资产补齐：自适应图标、启动图标、空态插画克制化；不内嵌字体，不引入额外设计系统 | 图标在各密度清晰；APK 体积不超预算 |
| T31 | 全局组件审计：Snackbar/Loading/ButtonGroup/SegmentedButton/Dialog/Sheet、状态与语义 | 组件走查清单归零；无未封装裸组件（除平台输入控件） |

## P1：质量与性能

| ID | 事项 | 验收 |
| --- | --- | --- |
| T32 | macrobenchmark：启动、首页滚动、视频起播、弹幕帧耗时；必要时补 androidTest 帧节奏测试 | 基线与改进前后对比；不超 PRD 性能预算 |
| T33 | 真机回归与错误路径：无网、弱网、CDN 切换、清晰度/分 P 切换失败回滚、字幕/手势/PiP | 错误态可恢复；无崩溃 |
| T34 | 工程基础：CI、版本号/CONTRIBUTING、许可门禁 SEC-06（GPL-NC/NoClaude 与 GPL 兼容冲突登记） | CI 通过；许可清单可追溯 |

## P2：契约、登录与写操作

| ID | 事项 | 验收 |
| --- | --- | --- |
| T35 | T26 契约冻结：PGC 首页/时间表/season/section/playurl、私信会话/历史/发送/未读、弹幕发送端点/参数/风控；抓包+脱敏 fixtures | 每域 fixtures 可回放，替换 T26Pending* 实现 |
| T36 | 极验 Spike：先无 WebView 原生方案；只有证明不可行才启用 AUTH-09 条件回退 | 决策记录与安全评审；默认不引 WebView |
| T37 | 登录态契约：TV 扫码、密码/短信风控二次验证、Cookie 刷新与失效清理 | 真账号联调通过，会话安全存储验证 |
| T38 | 番剧、私信、弹幕发送落地；写操作失败与风控错误可恢复 | 对应 PRD MUST 验收通过 |

## P3：发布与跨平台

| ID | 事项 | 验收 |
| --- | --- | --- |
| T39 | 签名发布流程、升级迁移、发布说明 | 签名 APK 可安装升级；版本与 changelog 齐全 |
| T40 | Linux 桌面/CMP 预研：复用纯 JVM core，验证 CMP 1.13+ 与桌面媒体栈（mediamp/mpv）以及 LGPL 边界 | 技术验证原型；不影响 Android 主包 |
| T41 | v1.1 能力：下载、直播、高级弹幕，按 PRD COULD 排期 | 独立验收 |

## 依赖与风险

- T27–T31 为当前最高优先级；T32 之后才进入性能与契约工作。
- T35 是 T37/T38 的前置门禁；T36 与 T35 可并行。
- 真实账号、写接口、极验与宏基准尚未验证；release unsigned 不可安装。
- 未验证：真机键盘/AV1/HEVC/HDR/PiP、TalkBack 全量、200% 全页面、Linux/CMP。
