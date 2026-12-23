# 性能优化记录（2026-12-23）

依据：当前仓库源码、`docs/technical-design.md` §6 / §9、AVD CampusRun_API36（Android 16、x86_64、1080×2400、420dpi、SwiftShader 软件渲染）与 Gradle 输出。

## 已落地

| 范围 | 改动 | 位置 |
| --- | --- | --- |
| 启动路径 | AppContainer 懒装配；Application 先用启动壳出帧（主题 + BilumeLoading），ready 后组合完整 NavDisplay；BootstrapCoordinator 在 Dispatchers.Default 预热设置、网络、鉴权、仓库与 Coil ImageLoader；失败放行并可重试 | `app/src/main/kotlin/app/bilume/{AppContainer,BootstrapCoordinator,BilumeApplication,BilumeApp}.kt` |
| 根主题与鉴权观察 | 根界面只收集外观字段窄流；authState 由轻量镜像提供，避免启动路径读取完整仓库图 | `BilumeApp.kt`、`AuthStateBridge.kt`、`theme/BilumeAppTheme.kt` |
| 列表与卡片 | 视频卡/动态卡/动态图片网格移除 BoxWithConstraints，按窗口宽度档与嵌套留白估算图片宽度；动态图片估算计入 720dp 阅读宽、容器与嵌套内边距；Lazy 项补 key/contentType | `core/ui/.../VideoCard.kt`、`feature/dynamic/.../DynamicImage.kt`、`DynamicCard.kt` |
| 播放器重组 | 位置文本、进度滑杆与字幕覆盖层改为叶子收集位置流；字幕暂停时仍按当前位置刷新；视频位置流带单调 epoch 并在归约/应用/预取/自动跳过处校验，丢弃切换清晰度、分 P 或重载之前的旧位置 | `feature/video/.../VideoViewModel.kt`、`PositionProcessing.kt`、`SubtitleCues.kt`、`PlayerPane.kt` |
| 其余 | Coil 复用 CdnClient 的单一 OkHttpClient 并懒加载；LocalSystemReduceMotion 全应用单一 ContentObserver；DynamicText 改自定义 Layout 不在测量后写状态；Profile 骨架改普通 Column | `app/.../AppContainer.kt`、`core/designsystem/.../BilumeMotion.kt`、`feature/dynamic/.../DynamicText.kt`、`feature/profile/.../ProfileTabContent.kt` |
| 性能测量 | FrameTimingBenchmarks 覆盖首页滚动、视频播放、评论面板；分别编译 None 与 Partial(BaselineProfileMode.Require)；BaselineProfileGenerator 拆分启动（includeInStartupProfile=true）与首页滚动、播放/暂停、发送弹幕、评论面板（false）；移除游客态不可达的动态流 journeys | `benchmarks/.../FrameTimingBenchmarks.kt`、`baseline-profile/.../BaselineProfileGenerator.kt`、`UiJourney.kt` |

## 测量与验证（模拟器）

| 项 | 结果 | 口径 |
| --- | --- | --- |
| 冷启动首帧 | 优化前 5 次：13713/10356/9451/8909/7899 ms，中位约 9451 ms；异步启动路径后 6 次：7395/6796/7283/7901/9540/9382 ms，中位约 7648 ms，约降 19% | `am force-stop` 后 `am start -W` TotalTime；仅首帧，不含 ready 后推荐流就绪；AVD 软件渲染，不代表真机 |
| 首页渲染 | 最新 dev APK 安装启动后首页推荐/热门/继续观看与真实封面正常显示；当前 logcat 无新 FATAL | 模拟器 zh-CN |
| 视频播放 | 先前异步启动版本的实测：打开视频约 16s 后 DASH 画面与弹幕播放，无 FATAL；后续视频位置/字幕修复未在模拟器逐项重测 | 模拟器，网络加载较慢 |
| 构建与测试 | 全量 Gradle 构建成功（1856 tasks，3m41s）；结果 XML 汇总：非 app 793 项、app dev 24 项，0 失败 0 错误 0 跳过 | `./gradlew test :app:testDevUnitTest :app:assembleDev :app:assembleRelease :app:lintDev :baseline-profile:assemble :benchmarks:assemble architectureCheck checkReleaseApkSize --console=plain --no-build-cache` |
| Lint | 0 errors / 14 warnings | `app/build/reports/lint-results-dev.xml` |
| APK | release unsigned 3,990,052 bytes（3.81 MB，15 MB 预算内）；dev 25,548,238 bytes | `checkReleaseApkSize` 通过；release 未签名 |
| Baseline Profile | 仓库保留 2026-12-22 生成的 `baseline-prof.txt` / `startup-prof.txt`；新生成器编译通过，但本次在模拟器执行 `:app:generateReleaseBaselineProfile` 超过 15 分钟未完成并中止，未验证新生成器产出 | 需单独重跑并确认耗时 |
| Macrobenchmark | 未运行 | 收益数字未测 |

## 未验证

- 新 BaselineProfileGenerator 在模拟器的实际生成与耗时；FrameTimingBenchmarks / StartupBenchmarks 的帧耗时与启动收益。
- 真机硬件解码、AV1/HEVC/HDR、PiP、手势、键盘、TalkBack；真实账号与写接口。
- 视频位置 epoch 与字幕修复只有单测，未在设备上手工复测。
