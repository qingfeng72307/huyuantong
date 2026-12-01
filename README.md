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
.\gradlew.bat :app:testDebugUnitTest --tests "com.hzu.campus.WeekParserTest" --tests "com.hzu.campus.RealDataTest" --tests "com.hzu.campus.QzClientTest"
```

**Linux / macOS**

```sh
./gradlew --version
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest --tests "com.hzu.campus.WeekParserTest" --tests "com.hzu.campus.RealDataTest" --tests "com.hzu.campus.QzClientTest"
```

Debug APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。测试报告位于 `app/build/reports/tests/testDebugUnitTest/index.html`。以上三个测试类不使用校园网或真实账号。依赖已缓存时，可为测试命令添加 `--offline`。

如果需要本地 Release 产物，可以将构建任务改为 `:app:assembleRelease`。当前 Release 使用本机的 debug 签名，自建 APK 不能作为官方签名包发布，签名不同也无法覆盖安装已有版本。

常见问题：

- **Java 版本错误**：运行 Wrapper 的 `--version` 检查 JVM。根据使用的入口调整 Android Studio 的 Gradle JDK 或终端的 `JAVA_HOME`。
- **找不到 SDK 或 SDK 组件**：检查 `ANDROID_HOME`、`local.properties` 和 SDK Manager 中的已安装组件。在同一 SDK 环境中运行 `sdkmanager --licenses` 并按提示接受许可。
- **Gradle 或依赖下载失败**：检查能否访问 Gradle 分发站和项目的 Maven 仓库。需要代理时，在用户目录的 `.gradle/gradle.properties` 设置 `systemProp.https.proxyHost` 和 `systemProp.https.proxyPort`。在国内网络环境下，可临时将 `gradle/wrapper/gradle-wrapper.properties` 中的下载地址改为 `distributionUrl=https\://mirrors.cloud.tencent.com/gradle/gradle-8.7-bin.zip`。保留官方 `distributionSha256Sum`，校验失败时请检查镜像或切回官方地址。

## 免责声明

- 仅供学习交流与个人使用，请勿用于任何商业用途
- 所有业务操作（支付/充值/开阀/签到）请使用官方 App，本项目只做只读展示
- 逆向分析仅针对本人在校合法使用的账号，未绕过任何支付或鉴权
- 使用本项目产生的任何后果由使用者自行承担

## License

MIT
