# Android 页面上的数据从哪里来

以原作者 `main@5bd25d4` 的实现为基线。下面是从正式页面、Kotlin 桥一直追到客户端调用的读码结果。真实校园账号和各服务线上返回值仍需设备验收。

| 页面数据 | 原始来源和本机处理 | 页面如何使用 |
| --- | --- | --- |
| 课表、实践课 | 正方教务 `zfjw.zjhzu.edu.cn` 的学生课表查询。学校 CAS `ca.zjhzu.edu.cn` 负责身份认证。学年、学期决定所读课表，周次和节次由本机解析。自定义课程单独保存在本机 | 周视图合并两类课程。页首按北京时间和实际教学周显示正在上或即将上的课，翻周不改变今日摘要。来源行只在存在手动课程时标出它。学期未确认时保留校准入口 |
| 成绩、GPA、考试 | 正方个人成绩和考试信息查询。GPA 优先读学生学业情况页的 `showGpa`，读不到时才按课程学分和绩点加权。旧缓存只保存最终数值 | 分页签、按学期查看，保留科目与考场详情。用“平均绩点 GPA”兼容两种口径 |
| 作业 | 学习通的 `mooc1-api.chaoxing.com` 返回课程列表，`mooc1.chaoxing.com` 提供课程内作业。实际执行的 `fetchWorksAll()` 逐课扫描，按课程与班级去重，记录每次成功读取的班课数。无法识别的列表保留为未读取；断网、登录失效或服务限流会提前停止。任务消息与收件箱方法存在于源码，并非该入口的主链路 | 学习通列表用于查看已读到的作业。“手动作业”由用户在本机添加、管理，不上传到学习通。只有目录中所有班课均读取成功才显示空待办；部分成功显示覆盖数、可用的上次结果和重试入口 |
| 钱包、消费明细 | 趣智校园 `v3-api.china-qzxy.cn` 的钱包与月账单是两个查询。月账单合并多种账单类型并按订单标识去重 | 钱包卡显示余额（元）及最近消费时间。查看明细和打开官方小程序开阀是独立操作 |
| 寝室水电 | 易校园的 `application.xiaofubao.com` 按房间查询。存在手动选择时优先使用该房间，否则取绑定房间。总余额取金额字段；分表余量取表计字段，电表为度，水表为吨 | 先看房间、余额和余量。缺少房间时显示“待选寝室”，通过原有寝室选择器继续。零余额保留，缺失值显示横线 |
| 饮水 | U净 `phoenix.ujing.online` 的订单历史与饮水订单详情。本机根据订单聚合今日、本周和本月；详情能读到毫升数时折算成升，否则可能按金额及费率估算 | 今日升数为主值，显示订单笔数和周期合计，标明可能含估算。可以逐月查看用水记录，扫码接水使用官方小程序 |
| 工作台、提醒、桌面卡 | 工作台是本地校内站点目录和系统导航。课程提醒使用本地课程、学期及权限状态。桌面卡片从课程或已成功查询的服务摘要读取 | 外部网站用对应入口打开。提醒和卡片复用应用数据，不另行登录学校或生活服务 |

### 顺着代码核对

- [页面入口和路由调用](../app/src/main/assets/web/app.js) → [Android 数据桥](../app/src/main/java/com/hzu/campus/net/Bridge.kt) → 对应的 [ZfClient](../app/src/main/java/com/hzu/campus/net/ZfClient.kt)、[CxClient](../app/src/main/java/com/hzu/campus/net/CxClient.kt)、[QzClient](../app/src/main/java/com/hzu/campus/net/QzClient.kt)、[YxyClient](../app/src/main/java/com/hzu/campus/net/YxyClient.kt) 或 [UjingClient](../app/src/main/java/com/hzu/campus/net/UjingClient.kt)。
- [服务卡](../app/src/main/assets/web/service-card.js)先检查对应服务的绑定状态，按上游缓存策略读取。主动刷新只刷新这一张卡。查询失败保留本卡已有读数并标明上次结果；登录失效则清除展示并给出登录按钮。新结果含缓存时间时显示更新时刻，旧缓存缺时间时留空。
- 首页的“隐藏数值”保存在此设备，三张卡切页、刷新后沿用。用户主动打开的明细页显示原始业务数据。

### 复验

根目录运行 `node --test scripts/reminder-ui.test.cjs scripts/ui-model.test.cjs` 和 `node scripts/android-ui.verify.mjs`。后者在 Chrome 中打开正式 assets，通过合成桥测试数据口径、金额隐私、失败与恢复、绑定和选择寝室入口，以及 360/390/430 px 布局。截图和 JSON 位于 `build/android-ui-integration/`。Android 编译、Lint 和指定离线单测见根 README 及 CI。
