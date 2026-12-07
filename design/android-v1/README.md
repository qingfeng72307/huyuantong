# 湖院通 Android · 界面重构方案 01

依据用户要求，参考现有 iOS 客户端的设计语言，完成安卓端全流程的独立交互原型。
基线为 `codex/complete-info-widgets`（504316a），设计分支为 `codex/android-ui-redesign`。
本目录没有接入真实接口，不改动现有 Android / WebView 页面，也不包含 iOS 功能提交。

## 查看方案

直接用浏览器打开本目录 `index.html`，无需安装依赖或联网。电脑左侧目录可浏览全部 46 个页面，
右上角「全部界面」进入设计总览。手机宽度自动切换为完整应用预览；可从五个底部入口逐层进入。
「深色预览」切换主题。电脑界面左侧可切换正常、加载、空白、离线缓存、登录失效、请求失败六种状态。

![桌面交互预览](previews/desktop.png)

## 设计语言

- 参考 iOS 的大标题、分组列表、圆角卡片、系统蓝与克制层级，而不是照搬 iOS 系统权限或手势。
- 保留安卓五个主入口：课表、学习、工作台、服务、我的。账号、提醒、学期校准和小组件配置保持可达。
- 强调色 `#007AFF`，背景 `#F2F2F7`，卡片白色，正文 `#17181C`；深色采用纯黑背景、`#1C1C1E` 分组和更亮的蓝色。
- 默认大标题 34 px / 600 字重，分组标题 17 px / 600，列表正文 17 px / 400，辅助信息 12–13 px；主要尺寸用 rem 表达，课表作为密集信息允许更小字号。
- 8 pt 基础间距，卡片圆角 21 px，表单 11–13 px。常规按钮、开关外部命中区至少 44 px。
- 课表的蓝、绿、紫、橙用于区分课程；错误与风险始终配文案，不仅用颜色表达。
- 返回保留明确入口；销毁类操作先确认。正式安卓实现仍需支持系统返回、安全区域与系统字体缩放。

## 覆盖范围与现有实现对应

| 模块 | 原型覆盖 | 现有实现参考 |
| --- | --- | --- |
| 日程 | 完整 12 节周课表、周末、今日列表、课程详情、实践课程、添加编辑、课程管理 | `drawSchedule`、`showCourse`、`showAddCourse`、`showEditCourse`、`drawCourseManager` |
| 学习 | 学习通作业及详情、手动待办及新增、考试及详情、成绩及详情 | `drawStudy`、`drawCx`、`drawManualWorks`、`drawExamSection`、`drawGradeSection` |
| 校园 | 工作台搜索、快捷入口、站点容器、网络检测与 VPN | `drawWorkbench`、`/sites`、`/netStatus`、`/openSite`、`/openAtrust` |
| 生活 | 趣智钱包、一卡通摘要、账单、U净、水电、级联选寝、房间码 | `drawQzPage`、`drawUjingPage`、`drawElec`、`renderRoomPicker`、`renderCodeInput` |
| 账号 | 教务登录、教务网页登录、学习通/趣智/U净/易校园绑定、解绑确认 | `drawAccounts`、`doBind` 和各 Login Activity |
| 设置 | 学期校准、提醒时间、系统权限、同步、诊断、缓存、关于、更新、帮助 | `drawTermSettings`、`drawMsgSettings`、`drawMe`、`checkUpdate` |
| 桌面 | 课程/余额卡片画廊、内容组合、隐私、添加确认 | `InfoCardConfigActivity`、`WidgetInstaller`、`/pinWidget` |

详情页、外观入口、帮助组织和搜索属于设计建议，不表示当前正式产品已经支持全部新交互。
第三方登录、学校网页、短信验证码及系统权限只设计入口与交接状态，不重绘或模拟第三方实际页面。

## 可操作与演示边界

支持页面导航、课表切周与周末、服务搜索、手动待办勾选、金额显隐、课程过滤、深浅色、表单必填反馈、
设置开关、卡片内容/金额实时预览、破坏性操作确认、异步加载反馈和状态预览。
平台作业只能前往平台完成，不能通过本地勾选伪装提交。

所有用户、余额、学号、成绩、课程与图表均为虚构示例。原型无外部网络请求，不导入原生 Bridge，不保存凭据，
不发送短信、不充值、不添加真实系统提醒或桌面组件。表单保存只演示反馈，不持久化；筛选数据是有限静态样本。

## 验证与产物

`verify.mjs` 使用独立 headless Chrome，通过本机 CDP 检查 46 个页面在 360 / 390 / 430 px 的布局，
验证内部链接、周次、搜索、主题、总览、开关、页面状态、确认弹窗、金额隐藏和卡片预览。
截图及结果写入忽略目录 `build/android-design-v1/`；`previews/` 保存主要界面的实际浏览器截图。
本次实测：46 个页面 × 3 个宽度 = 138 次布局检查通过，内部链接与上述交互检查通过，未捕获 JavaScript 异常。
它不是 Android 真机测试，本阶段没有更换正式前端或构建 APK。

Windows PowerShell 复验（仓库根目录执行；需 Node 22+ 和 Chrome）：

```powershell
$profilePath = Join-Path (Get-Location) 'build/android-design-v1/browser-profile'
Start-Process 'C:/Program Files/Google/Chrome/Application/chrome.exe' -WindowStyle Hidden -ArgumentList @(
  '--headless=new', '--no-first-run', '--remote-debugging-port=9337',
  ('--user-data-dir="' + $profilePath + '"'), 'about:blank'
)
node design/android-v1/verify.mjs
```

验证脚本只连接该专用浏览器，结束后关闭它；不要将端口指向日常浏览器会话。

## 设计确认后的实施顺序

1. 抽取现有 `app.js` 页面与组件边界，建立颜色、字体和间距 token，保留所有 Bridge 契约。
2. 实装五个主页面与共用列表、表单、弹层，同时接入加载、缓存和错误状态。
3. 迁移账号、余额、课程编辑、提醒与桌面卡片配置，逐项核对功能和数据清理行为。
4. 在 Android WebView 验证系统返回、键盘遮挡、状态栏、字体缩放、TalkBack 与深色模式，再考虑合并 main。

本分支只交付设计方案，等待用户确认视觉方向；没有创建 PR 或自动合并 main。

## 字体更新

字体文档的事实核验、纠错及项目取舍见 [TYPOGRAPHY-REVIEW.md](TYPOGRAPHY-REVIEW.md)。
Apple 平台优先系统字体；其他平台回退到本地 WOFF2 可变字体 `Campus Sans`（Noto Sans SC 预览子集）。
子集从本机安装的 `NotoSansSC-VariableFont_wght.ttf` 离线生成；
[Google Fonts Noto Sans SC](https://github.com/google/fonts/tree/main/ofl/notosanssc) 是上游参考，
不表示本次输入已与上游文件校验一致。随附 `fonts/OFL.txt` 及 `fonts/source.json` 版本、哈希记录。
字体无需联网加载，也不包含 SF 或苹方文件。
主标题使用 600 字重，列表正文 400，按钮 500；金额启用等宽数字特性。
中文恢复自然字距，主要字体尺寸使用语义 token 与 rem，密集课表保持紧凑但不压缩字形。
这些是本项目的设计取舍，不是 Apple 的字重或字号禁令；rem 不代表已经验证系统 Dynamic Type。

该子集覆盖当前原型文案、拉丁字符和常用标点；新增文案后需运行 `subset-font.py` 重新生成。
任意用户输入依然依赖系统字体回退；正式产品须单独决定完整中文字体或安卓系统字体方案。
生成工具使用 FontTools / Brotli，只在构建时需要，不增加原型运行依赖。
