你是 Bilume 首页/搜索/动态三模块修复泳道的执行者。仓库 C:/Repos/Bilume。你独占 feature/home、feature/search、feature/dynamic 三个模块。

## 必读输入
- docs/audit-2026-12-23/draft/02-home-search.md.log（第 2、3 章）
- docs/audit-2026-12-23/draft/04-others.md.log 第 5 章（动态）
- docs/audit-2026-12-23/draft/09-roadmap.md 主线 A、C、D 节
- DESIGN.md 对应小节
- core/designsystem 新 API：BilumeStateMessage、骨架门控、bilumeFocusBorder/bilumeInitialFocus、BilumeSpacing、BilumeFixedColors——用它们，不自造

## 任务（按章逐条，优先 P0/P1；只用原生 M3/M3E 控件）

### 首页
1. 规范冲突落地：卡片统一 shapes.large 16dp；搜索胶囊 56dp 与 MD3 SearchBar 对齐；继续观看进度改 4dp 直线（wavy progress 只留媒体表现场景）；网格宽上限 840dp、feed 1280dp。
2. meta 行排版：UP 名与播放量间距token化，单行不左右飞散；数字 tnum。
3. 错误反馈统一：整页错误/行内条/Snackbar 三态用 BilumeStateMessage 体系；Snackbar 不重复出现同一错误。
4. 骨架接 200ms 门控；加载更多加可读标签。

### 搜索
5. 历史空态加行动（去逛逛/热门搜索入口按现有数据可得性）；搜索条 56dp 圆胶囊规范位。
6. 结果加载更多语义（contentDescription「正在加载更多」）；错误行内重试用 BilumeStateMessage 行内变体。
7. 输入框语义：hint/清除/返回按钮 contentDescription 补齐。
8. 结果卡焦点描边（bilumeFocusBorder）；键盘可操作。

### 动态
9. 卡片三层嵌套拆解：按 DESIGN.md 容器阶梯压成两层（去掉 surfaceContainerLow 20dp 外壳或内层嵌套卡片，具体按 audit 5.1 建议）。
10. 三套截断阈值（根级 6 行/嵌套 3 行/纯文字 4 行）统一为规范单值（按 audit 依据）；引用块时间 labelSmall 升档 labelMedium。
11. 图片/作者行焦点描边；正文排版 bodyLarge 落地。
12. 骨架门控、错误统一组件。

### 横切（三模块都做）
13. 间距硬编码迁移到 BilumeSpacing（本泳道模块内清零 4/8/12/16/24 裸 dp）。
14. bilumeInitialFocus 接到各页主内容区。
15. 空态/错误/加载三态截图位自查（不用真截图，但结构对齐 audit 验收描述）。

## 验收
1. ./gradlew compileDebugKotlin 全绿。
2. 每项 路径:行号 + audit 条目依据；三模块裸 dp grep 计数前后对比。
3. 禁止 TODO/stub。