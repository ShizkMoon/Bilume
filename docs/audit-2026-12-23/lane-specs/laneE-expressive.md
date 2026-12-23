你是 Bilume 表现层个性与动效泳道的执行者。仓库 C:/Repos/Bilume。前置：排版/token/视频页/外壳修复已全部落地并编译绿。你的任务是把 M3E 的动效与形状个性点睛到全站——克制，1-2 处高亮，不铺满。

## 必读输入
- docs/audit-2026-12-23/draft/09-roadmap.md 9.6 节
- docs/audit-2026-12-23/lanes/lane-m3e.md 动效/形状/弹簧数值部分
- docs/audit-2026-12-23/lanes/lane-bilby.md 转场/指示条插值做法
- DESIGN.md 动效小节

## 任务（全部用 MotionScheme 弹簧，禁写死 cubic-bezier；Reduce Motion 开时全部退化为 ~150ms 淡入淡出）

1. **pager 指示条连续插值**：视频页 SecondaryTabRow 指示条跟随 HorizontalPager 的 currentPage+currentPageOffsetFraction 连续滑动拉伸（Bilby 做法），领先边先行、跟随边追赶。
2. **播放/暂停 shape morph**：播放器主按钮按压时在圆角菱形/圆形间 morph（M3E shape morph 语言），尺寸脉冲用 expressive spatial fast 0.6/800——仅此一处用 0.6 档。
3. **导航转场 shared bounds**：底部导航/rail 指示 pill 在页签切换时连续滑动；卡→详情有 container transform 感的就用 sharedElement（Compose 1.7+ sharedTransitionScope 已在依赖里就用，没有就用 MotionScheme 标准 fadeThrough，不自造框架）。
4. **列表项出现/消失**：动态/评论列表插入删除项用弹簧位移动画（expressive spatial fast）。
5. **35 形状高亮**：空态插画或徽标处用 1 处 35 边形状点睛（全站不超过 2 处）。
6. **全站动效审计**：grep 硬编码 tween/cubic-bezier 替换为 MotionScheme 档位；透明度/颜色动画确认走 1.0 档。

## 验收
1. ./gradlew compileDebugKotlin 全绿。
2. 每处动效给 路径:行号 + 档位数值；Reduce Motion 退化路径逐处说明。
3. 禁 TODO/stub；禁装饰性堆砌——每处动效注一句它服务的认知目的。