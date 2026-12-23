你是 Bilume 番剧/私信/我的/设置四模块修复泳道的执行者。仓库 C:/Repos/Bilume。你独占 feature/bangumi、feature/messages、feature/profile、feature/settings 四个模块。

## 必读输入
- docs/audit-2026-12-23/draft/04-others.md.log 第 5-8 章（你的四个模块）
- docs/audit-2026-12-23/draft/09-roadmap.md 主线 A、C、D 节
- DESIGN.md 对应小节
- core/designsystem 新 API：BilumeStateMessage、骨架门控、bilumeFocusBorder/bilumeInitialFocus、BilumeSpacing——用它们

## 任务（按章逐条；只用原生 M3/M3E 控件）

### 番剧+私信门禁页（P0）
1. 门禁态改造：删除用户可见文案里的工程词汇（「接口待校验」「T26」「契约冻结」「时间表接口」）；空态改为说明+行动（去搜索/浏览官方番剧页入口，行动用现有导航能力内可实现的）。
2. 门禁不再映射成 Error：无 Error 图标、无必败重试按钮；结构用 BilumeStateMessage 的中性空态变体。
3. 番剧灰底封面占位：16:10 灰底+40dp 图标的重复大块视觉压制问题按 audit 建议处理（缩小占位图形对比或换表面色阶，标题层级恢复最重）。

### 私信
4. 会话行选中态强化：surfaceContainerHigh/Low 色差不足——按 M3 列表选中用 secondaryContainer 或加 3dp 指示条（参照 NavigationRail 指示语言），快速扫视可辨。
5. 输入框 28dp 圆角与 20dp 卡片圆角冲突收口：输入框圆角并入形状阶梯（20dp 或全圆胶囊规范位，二选一按 DESIGN.md）。
6. 气泡/输入区焦点与键盘路径。

### 我的（profile）
7. 未登录文案修正：「登录/注册」按钮与实际只有登录流程不符——按 audit 改动作文案或补注册入口（按现有能力）。
8. 我的服务网格视觉平衡：卡内元素左挤右空问题解决（对齐网格或居中分布，token 间距）。
9. 头像/统计数字 tnum 与排版主题落地。

### 设置
10. 主题/对比度选择自定义大胶囊改 SegmentedButton（connected segmented，M3E 原生控件），全宽均分。
11. 行高 token 四份拷贝合并为单一 SettingsRow 契约（min 56dp、padding 12/10dp）。
12. 下拉/滑块行：Slider 数值可读（value 文本或 contentDescription 带范围步进）；下拉用 ExposedDropdownMenuBox 规范组合。
13. 「建议」分组标题等文案修正（按 audit 8.x）；清空历史改 text 按钮样式降级危险感。
14. 宽屏设置双栏：左 264dp 自造导航列改标准 NavigationRail 语言或规范 list-detail 布局；上半屏后死白问题——内容阅读宽 ≤720dp 居中或加结尾留白结构。
15. 声明长文可滚动容器/截断展开（合规信息可读完）。

### 横切
16. 四模块裸 dp 迁移 BilumeSpacing 清零。
17. bilumeInitialFocus 接主内容区；空态/错误/加载三态统一组件。

## 验收
1. ./gradlew compileDebugKotlin 全绿。
2. 每项 路径:行号+audit 依据；门禁文案 grep 无工程词证据。
3. 禁止 TODO/stub。