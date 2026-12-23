你是 Bilume 导航外壳与系统交互泳道的执行者。仓库 C:/Repos/Bilume（Kotlin+Compose Material3 Expressive 1.5.0）。你独占 app 模块的 shell/navigation/res 区域，别人不碰。

## 必读输入
- docs/audit-2026-12-23/draft/01-global.md.log 导航外壳小节（1.x 里外壳/chrome 部分）
- docs/audit-2026-12-23/draft/09-roadmap.md 主线 C、D 节
- DESIGN.md 导航与外壳小节
- app/src/main/kotlin/app/bilume/shell/AppScaffold.kt 全文
- core/navigation、app/src/main/res/values 与 values-en

## 任务（只用 Material3/M3E 原生导航组件：NavigationBar/NavigationRail/NavigationSuiteScaffold 系）

1. **导航壳分支修正**：AppScaffold.kt:62-63,75-78,182-195,243-253 区域——Medium+TwoPane 不可达分支处理（修正条件或删除死代码并注释理由）；ShortBar 额外 Row/weight 嵌套清理，项均分；导航标签字重按排版主题。
2. **i18n 一致性**：app 界面文案全硬编码中文，只有导航 5 标签走资源（values-en 有英文）导致英文系统下「导航英文+正文中文」混合。决定方向：全站中文优先——删除 values-en/strings.xml 里 5 个 nav_* 条目（或整个 values-en 若只有这些），让导航与正文一致中文；在 values/strings.xml 注释说明「全站中文化前不再单独本地化导航」。
3. **预测返回**：shell 层 BackHandler 全部改预测返回兼容（条件启用 enabled= 仅在可返回时、允许中途取消）；首页根页签不拦截返回。检查 RootScreen/SecondaryScreen 的返回链。
4. **Snackbar host 接线**：shell 层换装第一泳道的 BilumeSnackbarHost（避让 navigationBars/IME、底部偏移跟随导航 chrome 实测高度）；保留各页面 snackbar 调用不变。
5. **底栏/rail 焦点与键盘**：导航项 2dp primary 焦点描边可见；方向键/Tab 顺序正确。
6. **导航转场**：各 destination 切换用 MotionScheme 标准位移动效；底部导航↔rail 切换窗口尺寸档时 chrome 形变连续（不闪断）。

## 边界
- 允许路径：app/src/main/kotlin/app/bilume/shell/**、app/src/main/kotlin/app/bilume/navigation/**、app/src/main/res/**、core/navigation/**。
- 不改 feature/*、core/designsystem/*、theme 接线。

## 验收
1. ./gradlew compileDebugKotlin 全绿。
2. 每项给 路径:行号；英文系统导航标签行为说明改动前后。
3. 禁止 TODO/stub。