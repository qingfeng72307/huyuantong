# 湖院通

一款为湖州学院学生打造的 Android 校园聚合应用（Kotlin + WebView H5），自用开源。

## 功能

- **课表**：正方教务同步，周视图滑动切换，今日高亮，自定义课程（长按删除、点击编辑），与桌面小组件数据互通
- **学习**：考试安排、成绩（含官方 GPA）、学习通作业（只读，不做签到/刷课/提交）
- **消息设置**：自动同步间隔（每次打开/半小时/一小时/六小时），上课提醒提前时间（5/10/15/20/30 分钟）
- **工作台**：校内网站聚合入口，一键直达
- **生活服务**：
  - U净饮水（余额 + 今日/本周/本月用水统计）
  - 趣智校园·洗澡（余额 + 用水记录，按月查看）
  - 易校园水电（电费/水费余额）
  - 进校码
- **桌面小组件**：
  - 4×2 课表组件（小米课程表风格：卡片式布局，上课中显示剩余分钟，上完自动切明日预告）
  - 2×2 下节课组件（大字显示下一节课名称和时间）
  - 一键添加（requestPinAppWidget）
- **上课提醒通知**：按设置提前分钟推送
- **多账号管理**：教务 / 学习通 / 趣智 / 易校园 / U净 各自独立绑定与解绑

## 技术要点

- 教务系统 CAS 单点登录逆向：AES-CBC 加密密码、WebFlow execution 状态推进
- 学习通 AES-CBC 密码加密（key=iv=u2oh6Vu^HWe4_AES）+ 课程/作业链路
- 趣智校园 V3 API（钱包/账单跨项目合并/使用码）
- 易校园（xiaofubao）shiroJID 会话 + 手机验证码登录
- U净（phoenix.ujing.online）订单列表 + 费率反推水量
- WorkManager 后台定时同步 + 上课提醒
- RemoteViews 卡片式小组件（RemoteViews 兼容性适配）
- R8 混淆（keep JS 桥 + kotlinx.serialization），release 包 2.4 MB

## 构建和测试

在 Android Studio 中打开**仓库根目录**，命令行也从这里运行。根目录的 `app/` 是当前应用，`hzu-campus/` 是旧工程副本。

1. 准备 JDK 17。使用 Android Studio 时，将 Gradle JDK 设为 17。使用命令行时，将 `JAVA_HOME` 设为 JDK 17 的安装目录。
2. 通过 Android Studio 的 SDK Manager 安装 **Android SDK Platform 34** 和 **Android SDK Build-Tools 34.0.0**。如果使用 Android SDK 命令行工具，将 `platforms;android-34` 和 `build-tools;34.0.0` 分别写入 `sdk-packages.txt` 的两行，再运行 `sdkmanager --package_file=sdk-packages.txt`。
3. Android Studio 会在根目录生成 `local.properties`。只用命令行时，设置 `ANDROID_HOME` 指向 SDK，或在根目录的 `local.properties` 中设置 `sdk.dir`（Windows 路径可用正斜杠，例如 `sdk.dir=C:/Android/Sdk`）。

仓库自带 Gradle Wrapper，无需另外安装 Gradle。首次运行需要联网下载 Gradle 8.7 和构建依赖。

**Windows PowerShell**

```powershell
.\gradlew.bat --version
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :app:testDebugUnitTest --tests "com.hzu.campus.WeekParserTest" --tests "com.hzu.campus.RealDataTest" --tests "com.hzu.campus.QzClientTest" --tests "com.hzu.campus.ReminderPolicyTest" --tests "com.hzu.campus.TimetableDataTest" --tests "com.hzu.campus.ReminderPlanTest" --tests "com.hzu.campus.SyncPolicyTest" --tests "com.hzu.campus.InfoCardDataTest"
```

**Linux / macOS**

```sh
./gradlew --version
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest --tests "com.hzu.campus.WeekParserTest" --tests "com.hzu.campus.RealDataTest" --tests "com.hzu.campus.QzClientTest" --tests "com.hzu.campus.ReminderPolicyTest" --tests "com.hzu.campus.TimetableDataTest" --tests "com.hzu.campus.ReminderPlanTest" --tests "com.hzu.campus.SyncPolicyTest" --tests "com.hzu.campus.InfoCardDataTest"
```

Debug APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。测试报告位于 `app/build/reports/tests/testDebugUnitTest/index.html`。以上八个测试类不使用校园网或真实账号。依赖已缓存时，可为测试命令添加 `--offline`。

如果需要本地 Release 产物，可以将构建任务改为 `:app:assembleRelease`。Release 需要维护者的项目签名文件。缺少该文件时 Debug 使用本机调试签名，无法覆盖安装使用其他签名的版本。

常见问题：

- **Java 版本错误**：运行 Wrapper 的 `--version` 检查 JVM。根据使用的入口调整 Android Studio 的 Gradle JDK 或终端的 `JAVA_HOME`。
- **找不到 SDK 或 SDK 组件**：检查 `ANDROID_HOME`、`local.properties` 和 SDK Manager 中的已安装组件。在同一 SDK 环境中运行 `sdkmanager --licenses` 并按提示接受许可。
- **Gradle 或依赖下载失败**：检查能否访问 Gradle 分发站和项目的 Maven 仓库。需要代理时，在用户目录的 `.gradle/gradle.properties` 设置 `systemProp.https.proxyHost` 和 `systemProp.https.proxyPort`。在国内网络环境下，可临时将 `gradle/wrapper/gradle-wrapper.properties` 中的下载地址改为 `distributionUrl=https\://mirrors.cloud.tencent.com/gradle/gradle-8.7-bin.zip`。保留官方 `distributionSha256Sum`，校验失败时请检查镜像或切回官方地址。

课表、成绩、作业和余额的提供方、估算口径及页面操作见[Android 数据来源](docs/android-data-sources.md)。

## 桌面信息卡

在「我的 → 桌面小部件」中添加「信息卡」，添加后点击卡片上的「设置」，选择下节课、易校园水电或趣智钱包。也可长按桌面空白处，从小部件列表添加「湖院通信息卡」。可以添加多张，每张独立选择内容，长按卡片可移动或调整大小，实际尺寸取决于手机桌面。

水电和钱包卡展示最近一次成功查询的结果。可以在服务页刷新，也可以在卡片设置中开启后台更新；卡片会显示更新时间或异常状态。水电卡跟随应用当前选择的寝室。切换账号、会话或寝室后，需要重新查询对应数据。卡片不会把缺失余额显示为零。下节课需要先确认学期设置，点击卡片可打开课表，余额卡点击进入对应服务详情。

开发验证包含 `InfoCardDataTest`。设备验收时应添加三张不同内容的卡片，逐张修改配置、取消修改、删除其中一张、横竖缩放并重启设备，确认其余卡片配置保留；再检查账号解绑和寝室切换后旧余额隐藏。桌面添加、布局与重启恢复仍需真机确认。

## 上课提醒与同步

在「我的 → 学期设置」中确认开学第一周的日期（自动对齐到周一）和总周数，再到「消息设置」开启上课提醒。首次升级及换学期后需要重新确认，不能把同步日期当作开学日期。课程时间按北京时间计算。

消息设置显示通知权限/渠道状态、精确提醒权限、下次计划提醒时间，以及课表最后同步成功时间和最近失败原因；可发送测试通知或立即同步课表。Android 12 及以上未允许精确提醒时采用可能延迟的调度，超过上课时间不会补发。设备关机、强制停止或厂商省电限制仍可能影响送达。

提醒和桌面组件读取同一份本地课程数据。后台同步只更新教务课表，保留手动课程；添加、修改、删除手动课程和调整提醒设置会重新安排提醒。解绑会取消课程提醒，手动课程仍保留，重新绑定后需要确认学期。仅成功获取教务课表会更新同步时间；失败时保留上一次缓存。

前端桥接回归测试使用 Node.js 22，无需安装 npm 依赖：

```sh
node --check app/src/main/assets/web/app.js
node --test scripts/reminder-ui.test.cjs
```

开发与设备验收说明见 [提醒与同步验证](docs/reminder-validation.md)。

## 免责声明

- 仅供学习交流与个人使用，请勿用于任何商业用途
- 所有业务操作（支付/充值/开阀/签到）请使用官方 App，本项目只做只读展示
- 逆向分析仅针对本人在校合法使用的账号，未绕过任何支付或鉴权
- 使用本项目产生的任何后果由使用者自行承担

## License

MIT


### 信息卡：后台更新、隐私与组合布局

在信息卡的「设置」中勾选一到三项内容，可以组合下节课、水电和钱包；每张卡片的设置独立保存。
可选择浅色、深色、蓝色配色，或开启宽卡片并排布局。宽度不足约 300dp 时自动改为纵向；
纵向组合每项需要约 110dp 高度，空间不足时先显示第一项并提示放大，不会把全部内容挤成不可读的小字。
不同手机桌面网格不同，建议组合卡使用 4×4 或更大尺寸，再按实际显示缩放。

- **后台更新**：默认关闭。在需要更新的卡片上开启「允许后台刷新余额」，使用系统 WorkManager 在联网时约每小时刷新所选服务。
  多张卡片共享同一服务查询；不查询消费明细、不提交密码。删除最后一张启用后台余额更新的卡片后取消任务。
  Android 省电、强制停止和网络限制可能延迟任务，并非实时余额。参见 [WorkManager 周期任务说明](https://developer.android.com/reference/androidx/work/PeriodicWorkRequest)。
- **失败与过期**：查询失败保留最后成功数据；登录失效后暂停该会话的后台查询，打开服务页重新登录/成功刷新后恢复。
  没有寝室时提示选择寝室；超过六小时或系统时间回退的数据标为较旧。账号、会话、寝室变化时不显示旧身份快照。
  易校园后台只使用已有 Cookie，不在后台重新登录；Cookie 失效时需打开应用恢复。
- **详情跳转**：点击课程进入课表，点击水电进入水电查询，点击钱包进入趣智明细；组合卡中各区域分别跳转。
  冷启动会等待页面与账户状态初始化，避免详情页被首页覆盖。
- **隐私模式**：每张卡片可隐藏课程名称、地点和余额。隐藏内容不传入桌面的 RemoteViews 文本；点击后进入应用查看。
  这不是应用锁，也不会隐藏应用内数据或用户另外添加的未开启隐私模式的卡片。

真机验收：添加多个不同配置实例，验证保存/取消、旋转配置页、缩放及窄屏回退、三种配色、各区点击、冷/热启动、
隐私开关、断网恢复、登录失效、切换账号和寝室、删除全部卡片、重启与桌面备份恢复。
自动化测试覆盖配置兼容、过期阈值、刷新选择、隐私文本和详情路由；系统桌面及真实服务仍需设备验收。
