# 字体文档核验与项目取舍

核验日期：2026-12-06。待核验文件：用户提供的 `ios-typography-spec.md`（v1.0）。原文件保持不变。

## 结论

这是一份混合了真实平台资料、作者审美偏好和技术错误的整理稿。文件没有作者身份、官方发布地址或逐项引用，无法确认其作者及来源；标注“依据 HIG”不等于 Apple 官方规范。不能将其中面向模型的“硬约束”直接作为项目要求。

核验依据为当日可访问的 Apple、W3C 和字体项目原始资料，不意味着逐一验证了每个 iOS 17 小版本的渲染行为。

## 逐项核验

| 原文主张 | 结论及处理 | 依据 |
| --- | --- | --- |
| 默认字阶的字号与 leading | 大体正确，但只是默认 Dynamic Type 档位。不是允许使用的全部尺寸；放大后的尺寸也不同。保留语义层级，不采用数值白名单。 | [HIG Typography](https://developer.apple.com/design/human-interface-guidelines/typography) |
| 只能用 400/500/600，禁止 Bold | 错误。SF Pro 有九种字重，HIG 也列有 Bold 强调字重。少用粗体可以是项目偏好。 | [Apple Fonts](https://developer.apple.com/fonts/)、[HIG Typography](https://developer.apple.com/design/human-interface-guidelines/typography) |
| 大标题必须负字距；34 对应 −.038em | 错误。当前 HIG 的 SF Pro tracking 示例中，28 和 34 的值分别为 +.014em、+.012em。它们同样不能直接套到中文或 Noto。 | [HIG Typography](https://developer.apple.com/design/human-interface-guidelines/typography) |
| Text/Display 在 20pt 分界；替代字体没有 optical size | 前半适合解释历史字体分工，不能作为所有字体文件的实现规则。当前 SF 使用可变光学尺寸；Inter 也支持 optical sizing。 | [Apple Fonts](https://developer.apple.com/fonts/)、[Inter 下载说明](https://rsms.me/inter/download/) |
| 中文一律 PingFang SC；700 永远无效 | 不成立。系统还有 TC/HK/MO 等区域字形。苹方六档字重这一事实不能推出所有平台的 700 都无视觉变化；字体匹配及合成粗体还受渲染设置影响。 | [Apple System Fonts](https://developer.apple.com/fonts/system-fonts/)、[CSS Font Synthesis](https://www.w3.org/TR/css-fonts-4/#font-synthesis-weight) |
| UIKit 使用 `.subhead` | API 名称错误，应为 `UIFont.TextStyle.subheadline`。 | [UIKit TextStyle](https://developer.apple.com/documentation/uikit/uifont/textstyle) |
| `.custom("SFPro-Regular", ...)` 可通用调用系统字体 | 不应依赖此字体名称。系统字体用语义样式；自定义字体应先注册，并配置相对样式缩放。 | [SwiftUI Custom Font](https://developer.apple.com/documentation/swiftui/applying-custom-fonts-to-text) |
| 将 preferred font 的 pointSize 传给 systemFont，再打开自动缩放即可 | 不应把一次计算出的数值当作保留了文本样式。保留 preferred descriptor，或用 `UIFontMetrics` 缩放自定义字体，并响应字号变化。 | [Scaling Fonts Automatically](https://developer.apple.com/documentation/uikit/scaling-fonts-automatically) |
| 透明度会使文字自动适配深色模式 | 错误。自适应来自动态语义色；固定 RGBA 的 alpha 不会自动反转颜色。原文 CSS 有明确的深色覆盖才会变化。 | [UIKit UI Element Colors](https://developer.apple.com/documentation/uikit/ui-element-colors) |
| CSS px 与 iOS pt 一一对应 | 只能作为正确 viewport 下的设计尺寸近似，不能当单位恒等式。CSS 自身的 `1pt = 4/3px`；无需按屏幕 DPR 把 CSS 字号乘 2 或 3。 | [CSS Absolute Lengths](https://www.w3.org/TR/css-values-4/#absolute-lengths) |
| 系统字号变化应驱动排版、避免固定高度裁字 | 可采纳。原生 Dynamic Type 与网页 rem 不是同一机制；最大辅助字号、换行及布局也应验证，不能只检查 AX3。 | [Apple：Get started with Dynamic Type](https://developer.apple.com/videos/play/wwdc2024/10074/) |
| 数字对齐必须切 SF Mono | 不必。金额可采用当前字体的 tabular digits；原生用 `.monospacedDigit()`，网页用 `font-variant-numeric: tabular-nums`，仍需字体具备该特性。 | [SwiftUI Monospaced Digit](https://developer.apple.com/documentation/swiftui/view/monospaceddigit())、[CSS Numeric Variants](https://www.w3.org/TR/css-fonts-4/#font-variant-numeric-prop) |
| Inter 最像 SF；禁止 Noto/思源；最多五种样式；1.5 行高错误 | 没有给出比较方法或足以支持绝对禁令的依据。属于审美取舍。中文行高、混排空格和字距应按实际字体及内容检查，不能称为 Apple 的通用禁令。 | 文档缺少证据；本项目以实际预览验收 |

文档还存在内部矛盾：禁止标题使用 `−0.5px`，却要求 34px 标题使用 `−.038em`，即约 `−1.292px`，收紧幅度更大；“只允许固定表格行高”又与后面的中文倍数行高建议冲突。

## 本项目采用的部分

1. Apple 平台优先系统字体；Windows / Android 原型使用本地开源字体回退，减少设备间差异。
2. 使用主标题、分组标题、正文、注释等语义 token；默认大标题 34、列表正文 17、注释 13 是本项目的起点，不是跨平台强制值。
3. 中文主标题和正文采用自然字距；正文避免过度加粗，增加说明文字的阅读空间。密集课表单独保留紧凑排版。
4. 金额、计数和时间启用等宽数字；深浅色使用明确的语义色变量。
5. 主要字号使用 rem；这不等于已实现或验证 Android 字体缩放、iOS Dynamic Type。正式接入时仍须做真机、最大字号和读屏验收。

## 字体与使用边界

本原型不包含 SF 或苹方字体文件。可调用系统字体不等于获准将文件打包到 Android；本次没有取得此类分发授权证据。

随项目提供的是本机已安装的 Noto Sans SC 字体生成的 WOFF2 文案子集。生成输入的名称、版本和 SHA-256 记录在 `fonts/source.json`；这些记录仅用于追踪，**不代表已与上游原始文件校验一致**。上游参考及许可见 [Google Fonts Noto Sans SC](https://github.com/google/fonts/tree/main/ofl/notosanssc) 和随附 `fonts/OFL.txt`。页面里的 `Campus Sans` 只是 CSS 别名。

子集在本机离线生成，不发送项目文字。它适合当前演示文案，不能覆盖所有用户输入；正式产品的字体体积、多语言、缺字回退和许可保留需要随接入一起验收。
