# 上课提醒与课表同步：实施和验收

## 四阶段提交

本次工作在 `codex/reliable-course-reminders` 上进行，起点是已有构建入口分支的 `1d94f62`。没有混入 `fix/week-parser-slash-separated-ranges` 上的解析器修复，没有修改嵌套旧工程 `hzu-campus/`。

| 顺序 | 目的 | 内容 |
| --- | --- | --- |
| 1 | 提醒判断正确 | 跳过正在上的课，选出窗口内所有待上课程；通知成功后去重；失败可重试；并发入口只提交一次通知；Android 7 不创建通知渠道 |
| 2 | 数据一致 | 用户确认第一周；严格验证日期并对齐周一；统一北京时间；教务与自定义课程分开保存；保留元数据；清除最后一门自定义课也更新提醒数据 |
| 3 | 按课程时间唤醒 | 单个下一次 AlarmManager 提醒；数据/设置变化后重算；重启、升级、时间变化后恢复；WorkManager 只负责联网同步；前后台复用原生课表获取与会话恢复 |
| 4 | 状态可见、故障可恢复 | 提醒开关、通知/渠道和精确提醒权限、测试通知、下次计划时间、同步成功/失败状态及重试；补充前端保存顺序与失败恢复测试；将新测试加入双平台 CI |

这些提交依赖前面的构建入口贡献。向上游发 PR 时，应先合并构建入口贡献，或以对应分支为 base 分层审阅，避免再次把构建贡献当作本次改动。

## 数据与调度约定

```mermaid
flowchart TD
    A[教务网站 / CAS 会话] --> B[TimetableSync：获取、必要时重登一次]
    B --> C[教务缓存与最后成功时间]
    D[手动课程编辑] --> E[独立自定义课程存储]
    C --> F[组合课表]
    E --> F
    G[用户确认学期日期与周数] --> H[按北京时间计算课程日期]
    F --> H
    H --> I[桌面组件]
    H --> J[下一次课程提醒计划]
    J --> K[AlarmManager 唤醒]
    K --> L[重新读取当前课表、开关和权限]
    L --> M[成功提交通知后记录已提醒]
    M --> J
```

- 课表时间、日期和周次统一按 `Asia/Shanghai` 计算。首次升级时旧的自动推断日期仅供用户参考，确认前暂停课程提醒。换学期会取消确认；普通刷新不会覆盖已确认的校历。
- `tt_cache` 存教务数据，`custom_courses_v2` 存手动课程；旧 WebView `custom_courses_v1` 在第一次读取时迁移，原始本地副本仍保留。旧混合缓存只清理明确标记或与现有手动课程完整匹配的混入行；缺少 `courseCode` 的旧教务课程不会被一律删除。历史上已经删除、又没有来源标记的残留行无法可靠区分，需要成功刷新一次教务课表才能完全清除。
- 本地编辑不更新教务同步时间。前台、后台、网页登录激活使用同一课表缓存格式，保留学生、学期和实践课信息。同步失败不清空旧课表。
- 自定义课程写入按顺序执行；未成功写入原生的数据保留在 WebView，并在后续读取时重试，旧响应不能覆盖新编辑。解绑保留手动课程，但清空教务缓存和学期确认并取消计划。
- 一次只登记下一次提醒；每次唤醒先从当前数据重新判断，不使用广播里的过期课程。重叠课程分别提醒；已开始的课程不补发。修改地点或周次不重复发送同一课程当日已经发出的通知。
- 通知检查覆盖应用通知开关、Android 13+ 权限及 Android 8+ 渠道开关。测试通知不修改真实课程的去重记录。
- Android 12+ 优先在获得授权后使用精确提醒；未授权或授权竞态时退回允许延迟的提醒。设置页显示实际调度模式和下次计划时间。参考 [Android 闹钟调度文档](https://developer.android.com/develop/background-work/services/alarms)。
- 关闭开关、解绑、换学期、删除课程或改变提前时间均会取消旧计划并按当前状态重算。开机、应用升级、修改系统时间/时区、授予精确提醒权限及返回应用时也会重算。
- 后台每 15 分钟有一次 WorkManager 执行机会，实际仅在所选间隔到期且有网络时同步教务课表，不承诺准时联网。`0` 表示打开时尝试同步，后台不拉取。旧的隐藏 WebView Job 已停止调度。
- 后台认证失败会暂停自动重登，要求用户重新绑定或主动重试，避免反复尝试密码；持久化的失败原因为固定文案，不保存服务端异常原文或凭据。

## 本地验证记录（2026-12-02）

环境：Windows、JDK 17、Gradle 8.7、SDK Platform 34 / Build Tools 34.0.0。AGP、Kotlin、SDK 版本未升级。

| 验证 | 结果 |
| --- | --- |
| `:app:assembleDebug` | 成功，产物 `app/build/outputs/apk/debug/app-debug.apk` |
| 7 个显式选择的 JVM 测试类 | 46 项通过，0 失败，0 错误，0 跳过；使用 `--offline` 执行 |
| `node --test scripts/reminder-ui.test.cjs` | 6 项通过，涵盖周次边界、串行写入、删除最后一门课、恢复竞态、失败重试和强制刷新 |
| `node --check app/src/main/assets/web/app.js` | 通过 |
| Git diff 空白检查 | 按仓库原有 CRLF 格式配置 `cr-at-eol` 后通过，未重写全仓库换行 |
| CI YAML | 已检查双平台、只读权限及 7 个明确的测试选择器；没有运行真实 GitHub Actions |
| Android Lint | 未通过：剩余 10 个原有错误、88 个警告；相同环境下基线为 14 个错误、88 个警告；对比错误类型、文件和消息，没有新增错误 |

JVM 测试数量：`WeekParserTest` 14、`RealDataTest` 4、`QzClientTest` 5、`ReminderPolicyTest` 5、`TimetableDataTest` 8、`ReminderPlanTest` 7、`SyncPolicyTest` 3。

测试报告在 `app/build/reports/tests/testDebugUnitTest/index.html`，Lint 报告在 `app/build/reports/lint-results-debug.html`。剩余 Lint 错误位于原有的 `MainActivity.onBackPressed`、`PinWidgetActivity`、`WidgetInstaller`、`QzClient` 和 `YxyClient`，没有通过新增 baseline、跳过检查或关闭校验来掩盖。

复现命令（PowerShell）：

```powershell
.\gradlew.bat --offline --no-daemon :app:assembleDebug :app:testDebugUnitTest `
  --tests com.hzu.campus.WeekParserTest `
  --tests com.hzu.campus.RealDataTest `
  --tests com.hzu.campus.QzClientTest `
  --tests com.hzu.campus.ReminderPolicyTest `
  --tests com.hzu.campus.TimetableDataTest `
  --tests com.hzu.campus.ReminderPlanTest `
  --tests com.hzu.campus.SyncPolicyTest
node --check app/src/main/assets/web/app.js
node --test scripts/reminder-ui.test.cjs
.\gradlew.bat --offline --no-daemon :app:lintDebug
git -c core.whitespace=blank-at-eol,blank-at-eof,space-before-tab,cr-at-eol diff 1d94f62 --check
```

Linux/macOS 将 Wrapper 入口替换为 `./gradlew`，续行符替换为 `\`。首次构建或 Lint 所需依赖尚未缓存时需联网；本地 Lint 初次离线缺少依赖，联网补齐后完成了基线和当前版本检查。

## 待完成的设备验收

以下没有在本地自动测试中模拟，不应视为已经通过：

1. Android 7、8、12、13/14 设备安装启动，提醒设置页面和两个桌面组件正常显示。
2. Android 13+ 首次申请、拒绝、再次进入系统设置、渠道关闭/恢复；权限关闭时不提示“测试发送成功”。
3. 精确提醒授权、拒绝、撤销后返回应用；检查下次计划时间和实际通知时间。
4. 熄屏/Doze、进程被系统回收、设备重启、升级后恢复；测试厂商省电限制。强制停止后通常需要用户重新打开应用。
5. 提前 5/10/30 分钟提醒、正在上的课与即将上的课重叠、两门同时开课；确认不重复、不补发已开始课程。
6. 修改课程、地点、周次，删除最后一门手动课程；已安排提醒应取消或改变，课表和组件一致。
7. 周日夜间的周一预告、学期开始前/结束后、切换学期、设备时区改变。
8. 使用测试账号验证校园网/VPN 不通、纯 Cookie 过期、密码重登成功/失败，确认失败保留缓存、成功时间准确，不反复自动尝试错误密码。
9. 解绑、重新绑定和切换账号；取消旧教务计划，新学期未确认前不提醒，手动课程按文档保留。
10. Windows/Ubuntu 的 GitHub Actions 实际运行。

当前具备本地代码审阅、草稿 PR 和设备测试条件；尚不能把这些离线结果等同于真机稳定性或正式发布验收。
