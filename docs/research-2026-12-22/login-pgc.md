# 调研：B 站网页登录与 PGC 接口（2026-12 现状）

> 证据性质：本报告为只读文档/源码调研，未向 B 站发起登录或播放请求。标注 **[文档]** = 公开文档镜像，**[实现]** = 2026 年活跃开源代码，**[未核实]** = 无直接证据。

## 0. 文档来源与时效

| 来源 | 状态 | 日期 |
|---|---|---|
| `SocialSisterYi/bilibili-API-collect` | 原仓库 2026-01-28 收到律师函后永久关停并删除文档 | 2026-01-28 |
| `lilocici/bilibili-api-collect-mirror` | 备份镜像，最后提交 2026-01-22；本报告文档主要依据 | 快照 2026-01-22 |
| `sessionhu.github.io/bilibili-API-collect/` | 文档站镜像（备用） | 未核实 |
| `Nemo2011/bilibili-api`（Python） | 2026-07-06 永久关停 | 2026-07-06 |
| `nilaoda/BBDown` | 已归档，分支 `DELETED` | 2026-05-14 |
| `biliup/biliup` | 活跃，`pushed_at` 2026-12-21，含密码/短信/扫码实现 | 2026-12-21 |
| `yutto-dev/yutto` | 活跃，`pushed_at` 2026-12-20，含网页扫码与 PGC v2 | 2026-12-20 |
| `bileizhen/CurrentMusicX` PR #402 | 2026-12-16 合并，实现网页密码/短信/扫码 | 2026-12-16 |

各文档最后提交时间：`password.md` 2024-09-19；`SMS.md` 2025-04-23（仅修链接）；`QR.md` 2024-01-29；`bangumi/info.md` 2025-01-03；`bangumi/videostream_url.md` 2024-07-26。

---

## 1. 密码登录（Web）

### 1.1 流程

1. 申请极验：`GET https://passport.bilibili.com/x/passport-login/captcha?source=main_web`
   - 返回 `data.type=geetest`、`data.token`、`data.geetest.gt`、`data.geetest.challenge`。
   - 旧接口：`GET http://passport.bilibili.com/web/captcha/combine?plat=6` → `data.result.gt/challenge/key`（文档称测试仍可用，2026 未核实）。
   - 极验验证后得到 `validate`、`seccode`；`seccode` 提交为 `validate + "|jordan"`。
2. 取 RSA 公钥与盐：`GET https://passport.bilibili.com/x/passport-login/web/key`
   - `data.hash`：16 字符盐，有效期 20 秒；`data.key`：PEM 格式 RSA 公钥。
   - 加密：`RSA/ECB/PKCS1Padding(hash + 明文密码)`，再 Base64。
   - 旧接口：`GET https://passport.bilibili.com/login?act=getkey`。
3. 登录：`POST https://passport.bilibili.com/x/passport-login/web/login`（`application/x-www-form-urlencoded`）

| 参数 | 必要 | 说明 |
|---|---|---|
| `username` | 是 | 手机号或邮箱 |
| `password` | 是 | Base64(RSA(hash+密码)) |
| `keep` | 是 | 文档为 `0`；实现常传 `0` |
| `token` | 是 | 步骤 1 的 `data.token` |
| `challenge` | 是 | 极验 challenge |
| `validate` | 是 | 极验结果 |
| `seccode` | 是 | `validate|jordan` |
| `go_url` | 否 | 默认 `https://www.bilibili.com` |
| `source` | 否 | `main_web`（独立页）/ `main_mini`（小窗） |

- 成功设置 Cookie：`sid`、`DedeUserID`、`DedeUserID__ckMd5`、`SESSDATA`、`bili_jct`。
- 成功响应：`code=0`，`data.status=0`，`data.refresh_token`、`data.timestamp`、`data.url`。

### 1.2 错误码（文档 + 2026 实现一致）

| code | 含义 |
|---|---|
| `0` | 成功 |
| `-105` | 验证码错误 |
| `-400` | 请求错误 |
| `-629` | 账号或密码错误 |
| `-653` | 用户名或密码不能为空 |
| `-662` | 提交超时，请重新提交 |
| `-2001` | 缺少必要参数 |
| `-2100` | 需验证手机号或邮箱 |
| `2400` | 登录密钥错误 |
| `2406` | 极验服务出错 |
| `86000` | RSA 解密失败 |

### 1.3 风控 / 手机号二次验证

- 触发表现：`code=0` 但 `data.status=2`（实现中 `1/2` 均可能），`data.message=本次登录环境存在风险, 需使用手机号进行验证或绑定`，`data.url` 携带 `tmp_token`、`request_id`、`source=risk`。
- 文档归因：请求头缺失、请求频率高、IP 异常等；网页端与手机端接口均可能触发。

| 步骤 | 端点 | 关键参数 |
|---|---|---|
| 风控极验 | `POST https://passport.bilibili.com/x/safecenter/captcha/pre` | `source=risk`（可选）→ `recaptcha_type=geetest`、`recaptcha_token`、`gee_gt`、`gee_challenge` |
| 风控发短信 | `POST https://passport.bilibili.com/x/safecenter/common/sms/send` | `tmp_code`、`sms_type=loginTelCheck`、`recaptcha_token`、`gee_challenge`、`gee_validate`、`gee_seccode` → `captcha_key` |
| 校验手机号 | `POST https://passport.bilibili.com/x/safecenter/login/tel/verify` | `tmp_code`、`captcha_key`、`type=loginTelCheck`、`code`、`request_id`、`source=risk` → `data.code` |
| 换取 Cookie | `POST https://passport.bilibili.com/x/passport-login/web/exchange_cookie` | `code`、`source=risk` → 设置登录 Cookie |

- `v_voucher`：文档未给出端点或参数，仅在响应头 `access-control-expose-headers` 出现 `X-Bili-Gaia-Vvoucher`。**[未核实]**
- 旧版 Web 登录：`POST https://passport.bilibili.com/web/login/v2`，`captchaType=6`、`username`、`password`、`keep`、`key`、`challenge`、`validate`、`seccode`；文档（2024）称“尚可正常访问”，2026 未核实。
- 2026 现状：`CurrentMusicX`（2026-12-16）仍实现上述网页密码流程，并额外先取 `buvid3/buvid4`（`GET https://api.bilibili.com/x/frontend/finger/spi`）；作者明确说明未做真机测试，且风控可能阻断。`biliup`（2026-12-21）的密码登录走 APP OAuth 端点 `POST https://passport.bilibili.com/x/passport-login/oauth2/login`，`captcha/challenge/seccode/validate` 可为空。**结论：网页密码登录接口存在且被 2026 年实现采用，但受极验与风控影响，成功率未核实。**

---

## 2. 短信验证码登录（Web）

| 步骤 | 端点 | 参数 |
|---|---|---|
| 国家/地区码 | `GET https://passport.bilibili.com/web/generic/country/list` | 无；返回 `data.common[]`、`data.others[]`（`id`、`cname`、`country_id`） |
| 发送短信 | `POST https://passport.bilibili.com/x/passport-login/web/sms/send` | 全部必要：`cid`（国际冠字码）、`tel`、`source`（`main_web`/`main_mini`）、`token`、`challenge`、`validate`、`seccode`（`validate|jordan`）→ `data.captcha_key` |
| 短信登录 | `POST https://passport.bilibili.com/x/passport-login/web/login/sms` | `cid`、`tel`、`code`、`source`、`captcha_key` 必要；`go_url`、`keep` 可选 |

- 同手机号 60 秒冷却；验证码 5 分钟有效；`captcha_key` 必须与发送时一致。
- 发送错误码：`0`、`-400`、`1002` 手机号格式错误、`1003` 验证码已发送、`1025` 永久封禁、`2400`、`2406`、`86203` 发送次数上限。
- 登录错误码：`0`、`-400`、`1006` 验证码错误、`1007` 验证码过期。
- 成功 Cookie：`DedeUserID`、`DedeUserID__ckMd5`、`SESSDATA`、`bili_jct`、`sid`。
- 前置：仍需完成极验，取得 `token/challenge/validate/seccode`。
- APP 对应端点：`POST https://passport.bilibili.com/x/passport-login/sms/send` 与 `POST https://passport.bilibili.com/x/passport-login/login/sms`；参数含 `login_session_id`、`recaptcha_token`、`gee_challenge`、`gee_validate`、`gee_seccode`、`channel=bili`、`buvid`、`local_id`、`statistics`。响应可能返回 `data.recaptcha_url` 触发二次极验（`biliup` 2026 实现）。
- 2026 现状：`CurrentMusicX`（2026-12-16）网页短信发送/登录使用上述端点，错误码一致；`biliup`（2026-12-21）实现 APP 短信流程。**未核实**：网页短信在 2026 年是否额外要求 `buvid3`/设备指纹或更高风控等级。

---

## 3. 扫码登录（Web）

| 步骤 | 端点 | 参数与响应 |
|---|---|---|
| 申请二维码 | `GET https://passport.bilibili.com/x/passport-login/web/qrcode/generate` | 无必要参数（`yutto` 传 `source=main-fe-header`）→ `data.url`、`data.qrcode_key` |
| 轮询 | `GET https://passport.bilibili.com/x/passport-login/web/qrcode/poll` | `qrcode_key` 必要 → `data.code`、`data.url`、`data.refresh_token`、`data.timestamp` |

- `data.code`：`86101` 未扫码；`86090` 已扫码未确认；`0` 已确认（随后访问 `data.url` 或读取 Set-Cookie）；`86038` 二维码失效/超时。
- 二维码有效期 180 秒；成功设置 `DedeUserID`、`DedeUserID__ckMd5`、`SESSDATA`、`bili_jct`（抓包亦见 `sid`）。
- 无需极验，不走 `captcha` 接口。
- 旧版 `GET https://passport.bilibili.com/qrcode/getLoginUrl` 与 `GET https://passport.bilibili.com/qrcode/getLoginInfo` 已失效（返回 `code=20000`，“该版本已不支持当前功能，请升级新版本！”）。
- TV 扫码：`POST https://passport.bilibili.com/x/passport-tv-login/qrcode/auth_code` 与 `/qrcode/poll`（`appkey`、`local_id`、`ts`、`sign`；状态 `86039` 待确认、`86090` 已扫未确认、`86038` 过期；成功返回 `access_token`，默认 180 天）。
- 2026 现状：`yutto`（2026-12-20）与 `CurrentMusicX`（2026-12-16）均使用 Web 扫码端点及同一组状态码。**结论：Web 扫码登录在 2026 年仍可用，是最稳定的网页登录方式。**

---

## 4. PGC 番剧接口

### 4.1 番剧详情与剧集列表

| 端点 | 方法 | 参数 | 说明 |
|---|---|---|---|
| `https://api.bilibili.com/pgc/view/web/season` | GET | `season_id` 或 `ep_id`（二选一） | 番剧详情；`code`：`0` 成功、`-404` 错误 |
| `https://api.bilibili.com/pgc/web/season/section` | GET | `season_id`（必要） | 分段剧集；文档标注鉴权方式为 Cookie(`SESSDATA`) 或 APP |
| `https://api.bilibili.com/pgc/review/user` | GET | `media_id`（必要） | 剧集短评；`result.media.new_ep.id` 为最新一话 epid |

- `result.episodes[]` 关键字段：`id`、`ep_id`、`cid`、`aid`、`bvid`、`title`、`long_title`、`pub_time`、`status`、`badge`（如“会员”“限免”）、`badge_type`、`badge_info`、`rights{allow_demand, allow_dm, allow_download, area_limit}`、`vid`（`vupload_{cid}`）。
- 文档称 `episodes[]` 内不含 `is_preview`、`vip`；`is_preview` 仅在 `result.rights` 出现；VIP 限制通过 `badge=会员`、`payment.vip_*`、`user_status.pay`、`rights.only_vip_download` 体现。
- `result.total`：未完结常为 `-1`，已完结为正整数；`publish.is_finish` 0/1。
- `section` 端点返回 `main_section.episodes[]` 与 `section[].episodes[]`，`section.type`：0 正片、1 PV&其他、2 OP&ED；剧集字段为 `id`、`cid`、`badge`、`badge_info`、`is_premiere`、`status`（会员集示例 `status=13`）。
- 文档日期：`bangumi/info.md` 最后更新 2025-01-03。

### 4.2 PGC 播放地址（playurl）

**当前主用：v2**

`GET https://api.bilibili.com/pgc/player/web/v2/playurl`

| 参数 | 说明 |
|---|---|
| `ep_id` | 剧集 epid；PGC 内容主参数 |
| `avid` / `bvid` / `cid` | 稿件/视频标识，可辅助定位 |
| `qn` | 清晰度代码；`yutto` 传 `127`；`100` 为“智能修复” |
| `fnver` | 固定 `0` |
| `fnval` | 格式位掩码；常用 `4048`，`12240` 含智能修复；`16` 为 DASH |
| `fourk` | `1` 允许 4K |
| `support_multi_audio` | `true` |
| `from_client` | `BROWSER` |
| `drm_tech_type` | `2`，可展开 DRM 清晰度列表（BBDownNext 2026-12 实测） |

- 2026 实现证据：`yutto` 直接拼上述参数，**不做 WBI 签名**（无 `w_rid`/`wts`）；响应读取 `result.video_info.dash.video/audio`、`result.video_info.is_preview`；`result` 或 `video_info` 为空即无权限。
- 响应字段：`result.video_info.{quality, accept_quality, accept_description, support_formats[], is_preview, is_drm, dash, durl}`；`support_formats[]` 含 `need_login`、`need_vip`、`can_watch_qn_reason`。
- `fnval=12240` 在 Web 番剧端点可返回 `qn=100` 智能修复流；同一值用于 UGC `/x/player/playurl` 会返回 `-400`（2026-12 实测，非 PGC）。

**旧版 v1**

`GET https://api.bilibili.com/pgc/player/web/playurl`（Cookie `SESSDATA`）

- 参数：`ep_id` 或 `cid`（二选一）、`avid`/`bvid`、`qn`、`fnval`、`fnver=0`、`fourk`、`session`、`from_client=BROWSER`、`drm_tech_type=2`。
- `qn` 默认：未登录 32（480P），登录 64（720P）；`fnval`：0/2 FLV、1 低清 MP4、16 DASH，可按位或组合（16+64 HDR、+128 4K、+256 杜比音频、+512 杜比视界、+1024 8K、+2048 AV1、+12240 智能修复）。
- 响应：`result.quality`、`accept_quality`、`accept_description`、`accept_format`、`support_formats[]`（含 `need_login`/`need_vip`）、`vip_type`、`vip_status`、`has_paid`、`is_preview`、`video_codecid`（7 AVC、12 HEVC、13 AV1）。
- 错误码：`0` 成功、`-400` 请求错误、`-404` 无视频；取流 403 常见于 Referer/UA 不合法。流地址有效期约 120 分钟，过期重取。
- 需带 `Referer: https://www.bilibili.com`；高于 1080P 缺失 Referer 会失败。Web Referer 必须在 `.bilibili.com` 下，UA 非空。

### 4.3 登录 / VIP / 地区限制

- 480P 及以上需要登录 Cookie；1080P60 / 1080P+ 需要大会员；大会员专享番剧需登录。
- 未登录请求大会员专享集：v1 可返回 `code=0`、`is_preview=1`、`status=13`，仅给 MP4 试看 `durl`；v2 未登录时可能仍列出 `accept_quality` 但 `dash.video` 不含对应流。
- 2026-12 实现中的错误码映射：`-101` → 需登录；`87008` → 仅充电/付费；`-404`/`-403`/`-10403` 未登录时按需登录处理，登录后按不可用处理（KiliKili PR #875）。`-10403` 亦用于地区限制，但未在官方文档核实。
- DRM：部分番剧（如《教父2》ep260612）`is_drm=true`，`120`（4K）/`112`（1080P 高码率）的 `support_formats` 标 `need_vip=true, can_watch_qn_reason=3`；带 `drm_tech_type=2` 才能看到清晰度列表（BBDownNext #10，2026-12）。
- 非大会员登录用户可享“官方高音质/高清试看”类试用，2026-12 有实现加入（GiliGili PR #42）。

---

## 5. 未核实项与风险

- 未做真实请求；密码登录在 2026 年的实际成功率、是否强制 `buvid3`/指纹、`v_voucher` 是否必需均未核实。
- 旧版 Web 密码端点 `/web/login/v2`、旧验证码 `/web/captcha/combine`、旧扫码 `/qrcode/getLoginUrl` 的 2026 可用性：扫码旧版已确认失效，其余未核实。
- PGC v2 是否对所有分区都无需 WBI 签名：仅从 `yutto` 源码确认其实现未签名，未做线上验证。
- 剧集对象是否在 2026 年新增 `need_login`/`need_vip` 字段：文档（2025-01）未列，未核实。
- 文档镜像为 2026-01-22 快照；原仓库已于 2026-01-28 关停，后续接口变化无公开文档可查。
