# Android 新界面接入

> 以下是历史提交 `7ff3d25` 的接入和验收记录。合并上游 v1.7.0 后，冲突页面、原生入口及 CI 采用上游版本。现行页面、数据口径和浏览器验证以[数据来源与页面说明](android-data-sources.md)为准。旧版的手动外观切换和 20 组页面测试不代表当前版本。

分支：`codex/android-ui-business-integration`。基线：`f015b66`。
参考：`design/android-v1/`。正式入口：`app/src/main/assets/web/index.html`。

## 任务与验收

- [x] 统一正式 WebView 的字体、色彩、卡片、表单、弹层和底部导航。
- [x] 课表接入真实课程摘要、今日列表、周末切换，保留十二节课程、手动课程和学期校准。
- [x] 学习、工作台、生活服务、我的及全部现有二级流程应用新布局，保留原生接口。
- [x] 接入站点搜索、金额隐藏、外观设置和桌面卡片入口，不使用演示账号或余额。
- [x] 修正返回栈、弹层返回、迟到响应覆盖页面、缓存与新结果竞争等接入风险。
- [x] 浏览器契约回归：绑定/未绑定、空数据、错误、慢响应、保存、深浅色、窄屏及文字放大。
- [x] Android Debug 构建、Lint、离线单元测试；记录真实设备/账号的未验证项。
- [x] 提交和推送独立分支；不创建 PR，不自动合并 main。

## 范围原则

原型是设计依据，业务仍由正式 `Android.api`、`Native.api`、本地存储和现有 Kotlin 仓库实现提供。
校园登录、支付、系统权限和桌面添加使用原有真实入口。原型中的示例数据和模拟成功反馈不进入 APK。
不调整学校接口协议，不更换账号，不修改 `hzu-campus/` 旧副本，不改 iOS。
正式页面使用系统中文字体回退，不打包仅覆盖演示文字的字体子集。

自动化通过只能说明已覆盖的场景，不承诺零缺陷。真实校园服务、厂商系统、输入法、桌面和辅助功能需设备验收。

## 设计到业务的对应

原型里的独立页面在正式产品中按已有业务入口组织；详情可用底部弹层，账号绑定保留在账号管理中，不要求复制原型的 46 个演示路由。

| 设计内容 | 正式实现与数据来源 |
| --- | --- |
| 周课表、今日、下节课、实践课、课程详情 | `/timetable`、本地自定义课程；按校园时区和已确认学期计算。实践课不编造节次。 |
| 添加/编辑课程、课程管理、学期设置 | 原有本地存储与 `/updateWidgetData`、`/saveSettings`；保留课程 ID、备注及提醒同步。 |
| 作业、考试、成绩与详情 | `/cxWorks`、`/exams`、`/grades`。平台作业只读，手动作业仍为本地记录；没有假提交或假提醒。 |
| 工作台、网络状态、站点搜索 | Native `/sites`、`/netStatus`、`/openSite`、`/openAtrust`；搜索筛选实际返回的站点。 |
| 生活服务、余额、用水明细、寝室选择 | 沿用 `/qz*`、`/ujing*`、`/yxy*`。首页隐私按钮隐藏首页数值，详情按用户主动进入显示。充值/开阀仍交给官方服务。 |
| 登录、各服务绑定、解绑 | 保留正式接口与原生登录容器，账号不互相依赖；未绑定教务仍可管理生活服务账号。 |
| 提醒、同步、权限、缓存、更新 | 保留已有业务和系统入口；清理缓存增加确认。 |
| 外观 | `/appearance` 保存 system/light/dark，联动 WebView 与系统栏；字号读取 Android fontScale。 |
| 桌面卡片 | 新画廊连接 `/pinWidget`；原生添加和配置页采用相同分组卡片风格，保存仍走现有每实例配置。 |

第三方登录网页、校园网站、系统权限界面和启动器确认框由其提供方绘制，不嵌入仿制页面。

## 稳定性修复

- 课表请求使用序号，只接受最新响应；同步成功不能覆盖正在编辑的二级页面。
- 统一二级页与弹层返回，弹层先关闭，再返回来源标签，最后交给原生退出处理。
- 缓存响应晚于实时结果时不覆盖新结果；账单切月使用独立序号和所属 DOM，离开页面后停止绘制。
- 手动作业排序展示保留原存储索引，删除目标不随排序错位；平台作业刷新不会重复追加区块。
- 编辑课程保留备注，课程管理限制到十二节；未知/失败状态不伪装成空数据。
- 账号绑定/解绑成功后清理对应的网页月账单缓存；教务解绑使旧课表请求失效。
- 标题和服务端数据转义，表单关联 label，课程块可键盘操作，弹层支持焦点约束与返回焦点。

## 本地验证记录（2026-12-06）

环境：Windows、JDK 17.0.21、SDK Platform 34 / Build Tools 34.0.0、Gradle 8.7。

- `node --test scripts/reminder-ui.test.cjs scripts/ui-model.test.cjs`：12 项通过。
- `node scripts/android-ui.verify.mjs`：20 组交互、57 次布局检查通过；360/390/430 px、浅色/深色、150% 根字号，未捕获 JS 异常，无外部网络调用。实际执行正式 assets，测试 Bridge 仅在 `scripts/`。
- `gradlew.bat --offline --no-daemon :app:assembleDebug :app:lintDebug :app:testDebugUnitTest`（限定下列九类）：65 项通过；Lint 0 Error / 87 Warning。未关闭检查或修改基线屏蔽问题。
- 测试类：WeekParserTest、RealDataTest、QzClientTest、ReminderPolicyTest、TimetableDataTest、ReminderPlanTest、SyncPolicyTest、InfoCardDataTest、LoginResponseHintsTest，包名前缀均为 `com.hzu.campus`；不运行 ZfIntegrationTest。
- `git diff --check`：通过。Android 源文件原已提交为 CRLF，使用范围限定的 whitespace 属性保留原格式，避免整仓换行重写。

APK：`app/build/outputs/apk/debug/app-debug.apk`。
浏览器截图及 JSON：`build/android-ui-integration/`。
单元测试报告：`app/build/reports/tests/testDebugUnitTest/index.html`。
Lint 报告：`app/build/reports/lint-results-debug.html`。

### 复验

运行 Node 命令需 Node 22+ 及 Chrome（Windows 默认安装路径，Linux 默认 `google-chrome`，其他位置设置 `CHROME_PATH`）。脚本使用独立无界面浏览器配置、端口 9341，完成后关闭。

```powershell
node --test scripts/reminder-ui.test.cjs scripts/ui-model.test.cjs
node scripts/android-ui.verify.mjs
.\gradlew.bat --offline --no-daemon :app:assembleDebug :app:lintDebug :app:testDebugUnitTest `
  --tests 'com.hzu.campus.WeekParserTest' --tests 'com.hzu.campus.RealDataTest' `
  --tests 'com.hzu.campus.QzClientTest' --tests 'com.hzu.campus.ReminderPolicyTest' `
  --tests 'com.hzu.campus.TimetableDataTest' --tests 'com.hzu.campus.ReminderPlanTest' `
  --tests 'com.hzu.campus.SyncPolicyTest' --tests 'com.hzu.campus.InfoCardDataTest' `
  --tests 'com.hzu.campus.LoginResponseHintsTest'
```

首次依赖准备需联网，`--offline` 仅适用于已下载依赖的环境。JDK/SDK 设置见根 README。

## 尚需设备验收

初次验收时没有 Android 设备。后续已在 Android 12 模拟器安装 Debug APK 并验证系统外观切换。真实校园账号登录与验证码、第三方 App 跳转、启动器操作、系统返回手势、软键盘遮挡、TalkBack 和系统最大字号仍需设备验收。

交付定位为可安装的功能验收分支，尚不作为已完成真机验收的正式发布版本。CI 状态以对应提交的 GitHub Actions 实际运行结果为准。

## 上游登录提示改进移植

参考上游 v1.6.9 / v1.7.0 的 [ZfClient](https://github.com/qingfeng72307/huyuantong/blob/main/app/src/main/java/com/hzu/campus/net/ZfClient.kt)、[UjingClient](https://github.com/qingfeng72307/huyuantong/blob/main/app/src/main/java/com/hzu/campus/net/UjingClient.kt) 和两处 U净短信提示，按改动点移植，未整文件覆盖或合并其他版本功能。

- U净 405 / 阿里云挑战页特征返回明确风控提示；401 保持登录失效语义。普通 HTML 可能是网关错误，不仅因出现 doctype 就断言 WAF；其他非 JSON 内容也不再展示原始响应或乱码。
- 教务登录页缺少表单时按 aTrust、404、空页、其他异常给出网络与隧道指引，不再误导为学校改版。
- 两个 U净发码入口都提示“已请求发送，短信通常几秒内到达；没收到等 1 分钟再试”，保留冷却和失败反馈。登录页说明服务器地址、学校认证及开启隧道。
- 等待时间为重试建议，不保证届时恢复或短信必达；不自动重发、不绕过风控。
- 新增 8 项确定性响应测试及一组双入口页面回归，已进入 Windows / Linux CI。没有使用真实账号、实际发码或主动触发 WAF。

## 深色外观

Android 宿主使用 DayNight 主题。自有网页通过 `color-scheme` 和 `prefers-color-scheme` 跟随系统。主界面保留 WebView，切换外观时可以继续填写课程表单。第三方网页的配色由内容提供方控制。[Android 深色主题](https://developer.android.com/develop/ui/views/theming/darktheme) · [WebView 深色适配](https://developer.android.com/develop/ui/views/layout/webapps/dark-theme)

页面底色、卡片、输入框使用三个亮度层级。课表为同一门课保留相同色系，课程名、地点和“上课中”标签承担识别信息。按钮底色和按钮文字分别设色，余额与上次更新时间也分别检查。正文和小字的验收阈值为 4.5∶1。[WCAG 正文对比度](https://www.w3.org/WAI/WCAG22/Understanding/contrast-minimum) · [Google I/O 深色主题视频](https://www.youtube.com/watch?v=OCHEjeLC_UY)

`node scripts/android-ui.verify.mjs` 使用正式页面和测试数据运行深浅两种外观。结果写入 `build/android-ui-integration/verification.json`，含每个采样项的对比度。该目录还保存深色课表、服务页和课程表单截图。模拟器验收可在应用前台切换系统深色设置，观察状态栏、页面和底栏是否同步，再切回原始设置。
