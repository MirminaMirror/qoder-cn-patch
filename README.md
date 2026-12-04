# qoder-cn-patch

[![JetBrains Marketplace](https://img.shields.io/jetbrains/plugin/v/33828.svg?label=JetBrains%20Marketplace&logo=jetbrains)](https://plugins.jetbrains.com/plugin/33828-qoder-cn-patch)
[![Marketplace Downloads](https://img.shields.io/jetbrains/plugin/d/33828.svg?label=Marketplace%20Downloads&color=success&logo=jetbrains)](https://plugins.jetbrains.com/plugin/33828-qoder-cn-patch)
[![GitHub Release](https://img.shields.io/github/v/release/MirminaMirror/qoder-cn-patch?color=blue&logo=github)](https://github.com/MirminaMirror/qoder-cn-patch/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/MirminaMirror/qoder-cn-patch/total?color=success&logo=github)](https://github.com/MirminaMirror/qoder-cn-patch/releases)
[![Build](https://github.com/MirminaMirror/qoder-cn-patch/actions/workflows/build.yml/badge.svg)](https://github.com/MirminaMirror/qoder-cn-patch/actions/workflows/build.yml)
[![License](https://img.shields.io/badge/License-Apache_2.0-blue.svg)](LICENSE)
[![Target Platform](https://img.shields.io/badge/IntelliJ%20Platform-2023.1%2B-orange.svg)](https://plugins.jetbrains.com/)
[![Companion Target](https://img.shields.io/badge/Qoder%20CN-2026.814%2B%20%7C%202026.1126%2B-brightgreen.svg)](https://lingma.aliyun.com/)

🛠️ **Qoder CN (通义灵码) JetBrains 插件功能修复与增强伴生插件（Companion Plugin）**

针对 Qoder CN 新版（`2026.814–2026.1030` 与 `2026.1126+` / `2026.1203+`）相较于经典版本被官方移除或断流的核心功能，以**零字节码修改**的伴生插件方式恢复：声明 `depends` 依赖官方插件，通过双命名空间运行时反射内核兼容不同版本的包路径迁移，复用官方保留的补全管线与触发过滤链。

---

## 📸 效果演示 (Preview)

### 1. 🎬 行内补全与连环预测（动态演示）

<p align="center">
  <img src="docs/images/completion-demo.gif" alt="Qoder CN Patch Completion Demo" width="900" />
</p>

> **效果说明**：
> - **打字自动补全（含防抖与场景过滤）**：关闭官方 NEXT 编码预测后，输入停顿即可唤起灰色行内代码补全建议；支持可配置停顿防抖（默认 `400ms`）与官方 `TriggerExecutor` 场景过滤，减少连续打字打扰；
> - **Tab 连环预测**：按 `Tab` 键采纳建议后，立即无缝预测并提示下一行代码；
> - **多长度与 NEXT 手动触发**：支持 `Alt + C`（按设置长度）、`Alt + Shift + 1~4`（行级 / 较短 / 较长 / 超长）以及 `Alt + Shift + N`（手动触发一次 NEXT 编码预测）；
> - **状态栏入口**：编辑器右下角状态栏常驻 `Qoder Completion` 入口，点击直达配置面板。

### 2. ⚙️ 代码补全与光标高亮设置面板

<p align="center">
  <img src="docs/images/settings-preview.png" alt="Qoder CN Patch Settings Panel" width="900" />
</p>

> **配置说明**：
> - **设置树挂载**：挂载于 `Settings → Other Settings → Qoder CN → Qoder 代码补全设置`（英文界面为 `Qoder Completion Settings`）；
> - **补丁行为控制**：支持一键启停经典行内补全兜底，并自定义自动补全额外停顿防抖毫秒数（`0–5000ms`，默认 `400ms`）；
> - **光标高亮定制**：支持代码补全期间自定义光标高亮颜色（取色器支持）与加粗显示；仅在停顿确认触发或建议渲染时高亮，消除连续打字闪烁；
> - **代码补全配置**：完整恢复云端大模型开关、自动/手动触发补全长度（强制按设置透传）、IDE 补全弹窗联动与禁用语言列表。

---

## ✨ 修复与增强的功能清单

### 双版本兼容内核与行内补全调度

官方 `2026.814+` 将调度收敛至 NEXT 编码预测并删除经典补全入口；`2026.1126+` 进一步将上游包路径由 `com.alibabacloud.intellij.qoder.*` 迁移至 `com.qoder.intellij.*`。本插件通过双命名空间反射内核自动识别适配：

1. **打字自动补全兜底与防抖过滤**（`QoderClassicCompletionListener` / `ClassicCompletionCoordinator`）：
   - 仅当插件兜底开启、官方云端与自动触发开启、且官方 `NEXT` 编码预测关闭时介入，避免双重触发与重复渲染；
   - 支持可配置额外停顿防抖（默认 `400ms`，设 `0` 则仅使用官方内置 `75–500ms` 延迟），退格/粘贴/移动光标立即作废旧定时器；
   - 接入官方 `TriggerExecutorFactory.getCompletionExecutor()` 场景过滤链，跳过单词中间、无效语法节点与高频注释等打扰场景，并将光标高亮延后至防抖到期确认触发时再应用。
2. **手动触发补全与指定长度触发**（`QoderTriggerInlayAction` 系列）：
   - **`Alt + C`**：强制按设置页「手动触发补全长度」直调 `InlayPreviewRequest.generate(MANUAL)`，不受 NEXT 互斥限制且严格透传长度档位；
   - **`Alt + Shift + 1 / 2 / 3 / 4`**：分别固定触发 **行级 / 较短 / 较长 / 超长** 长度的经典行内补全，同时提供编辑器右键子菜单「按长度触发行内补全」。
3. **手动触发 NEXT 编码预测**（`QoderTriggerNextEditAction`）：
   - **`Alt + Shift + N`**：即使平时为避免打扰而关闭了官方 `NEXT` 自动预测，仍可通过该动作绕过 `isEnableNEXT()` 门控直调 `NewNesRequestBuilder.generate(...)` 主动拉起一次 NEXT 多行改写预测。
4. **Tab 采纳后下一行预测与光标移动预热**：
   - 捕获采纳写命令 `Apply Tongyi Inline Suggestion`，异步触发 `NextCompletionRequest.triggerNext`；光标纯移动时预热上下文并自动清理浮层与恢复原生光标。

### 设置界面、右键菜单与状态栏

5. **「Qoder 代码补全设置」面板**：涵盖补丁兜底与防抖延迟、光标高亮视觉配置，以及云端大模型开关、自动/手动触发长度、IDE 补全时展示行间建议与禁用语言列表；点击 Apply 实时推送后端。
6. **右键上下文菜单**：在编辑器右键 `Qoder CN 补丁操作` 中提供按长度触发子菜单、`触发 Qoder NEXT 编码预测 (Alt+Shift+N)`，以及恢复的「优化代码 (Alt+Shift+O)」「生成代码注释 (Alt+Shift+V)」「生成单元测试 (Alt+Shift+U)」「解释代码 (Alt+Shift+P)」与「框选代码对话 (Qoder Chat)」。
7. **状态栏设置入口**（`QoderPatchStatusBarWidget`）：替代官方删除的 `CosyCompletionTitleDisplayAction`，点击 `Qoder Completion` 直达补丁设置面板。

---

## 📦 下载与安装指南

### ⚠️ 前置要求

- **IDE 版本**：IntelliJ IDEA 及同类 JetBrains IDE `2023.1+`（`sinceBuild = 231`，无上限限制）。
- **官方插件**：请确保 IDE 中已安装官方 **Qoder CN (通义灵码) `2026.814+`**（兼容 `2026.814–2026.1030` 及 `2026.1126+` / `2026.1203+`）。

---

### 方式一：通过 JetBrains 插件市场在线安装（推荐）

- **在 IDE 内直接安装**：
  1. 打开 JetBrains IDE，进入 **Settings / Preferences** (`Ctrl + Alt + S` / `Cmd + ,`) → **Plugins** → **Marketplace**；
  2. 搜索 **`Qoder CN Patch`**，点击 **Install** 并按提示重启 IDE 即可。
- **通过插件市场网页一键安装**：
  - 访问 **[JetBrains Marketplace — Qoder CN Patch](https://plugins.jetbrains.com/plugin/33828-qoder-cn-patch)**（`https://plugins.jetbrains.com/plugin/33828-qoder-cn-patch`），在 IDE 运行时点击 **Install to ...** 即可直接安装；也可在 [Versions 页面](https://plugins.jetbrains.com/plugin/33828-qoder-cn-patch/versions) 下载离线安装包。

---

### 方式二：从 GitHub Releases 下载离线安装包

1. 前往 **[GitHub Releases 最新发布页](https://github.com/MirminaMirror/qoder-cn-patch/releases/latest)** 下载最新版本的 `Qoder Cn Patch-x.y.z.zip`（或历史 `qoder-cn-patch-x.y.z.zip`）发行包；
2. 打开 JetBrains IDE，进入设置：**Settings / Preferences** (`Ctrl + Alt + S` / `Cmd + ,`)；
3. 导航至 **Plugins** 页面，点击右上角的齿轮设置图标 ⚙️，选择 **Install Plugin from Disk...**；
4. 选中下载的 `.zip` 文件并确认，随后**重启 IDE** 即可完成安装。

> **快捷触发一览**：
> - **自动兜底补全**：关闭官方 `NEXT` 编码预测后自动生效（支持在设置页调整额外停顿防抖延迟）；
> - **`Alt + C`**（macOS: `Option + C`）：按设置长度手动唤起行内补全；
> - **`Alt + Shift + 1~4`**：分别按 **行级 / 较短 / 较长 / 超长** 手动触发补全；
> - **`Alt + Shift + N`**：在关闭 NEXT 自动触发的情况下手动召唤一次 NEXT 编码预测。

---

### 方式三：从源码构建与沙盒调试（开发者）

```bash
# 1. 克隆代码仓库
git clone https://github.com/MirminaMirror/qoder-cn-patch.git
cd qoder-cn-patch

# 2. 运行测试与构建发布包（产物位于 build/distributions/*.zip）
# Windows
.\gradlew.bat check buildPlugin
# macOS / Linux
./gradlew check buildPlugin

# 3. 启动默认基线（IC 2023.3 + Qoder 2026.814）沙盒调试
.\gradlew.bat runIde

# 4. 启动自定义 IDE / Qoder 版本的沙盒调试（首次运行若缺少 local.properties 会自动生成模板并提示配置）
.\gradlew.bat runIdeConfigured
```

---

## 🧪 验证清单（沙盒实测）

1. 官方设置中关闭 NEXT → 输入停顿后出现灰色行内补全（连续快打不提前闪光标）→ `Tab` 采纳 → 出现下一行预测。
2. `Alt + C` 与 `Alt + Shift + 1~4` 手动触发不同长度的经典行内补全。
3. 关闭官方 NEXT 时按 `Alt + Shift + N` 手动召唤一次 NEXT 编码预测。
4. `Settings → Other Settings → Qoder CN → Qoder 代码补全设置` 加载、修改防抖延迟/补全长度/禁用语言及光标高亮样式并 Apply 生效。
5. 编辑器右键 `Qoder CN 补丁操作` 菜单与框选代码对话可用；状态栏 `Qoder Completion` 点击直达设置面板。

---

## ❓ 常见问题排查 (FAQ / Troubleshooting)

### Q1: 打字时为什么没有出现灰色行内补全代码？
请依次排查以下设置项：

1. **检查官方 NEXT 预测状态**：打开官方 Qoder 设置中的 NEXT 选项，确认 **「启用 NEXT (编码预测)」处于关闭状态**（开启时由官方预测链路接管，本插件自动静默）；
2. **检查补丁总开关与防抖设置**：打开 `Settings → Other Settings → Qoder CN → Qoder 代码补全设置`，确认已勾选 **「启用经典行内补全兜底」**，且 **「自动触发补全长度」** 不为「关闭」；
3. **检查输入上下文与过滤场景**：当处于 Live Template 占位符跳转、存在选区、单词中间修改、或被官方 `TriggerExecutor` 判定为无效编辑位置时，自动补全会按规则抑制触发；
4. **手动快捷键测试**：按下 **`Alt + C`**（或 **`Alt + Shift + 1~4`**）测试是否能正常返回建议。

---

### Q2: 快捷键 `Alt + C`、`Alt + Shift + 1~4` 或 `Alt + Shift + N` 与其他插件冲突？

您可以随时在 IDE 中自定义：
1. 打开 **Settings / Preferences** (`Ctrl + Alt + S` / `Cmd + ,`) → 导航至 **Keymap**；
2. 搜索 `触发 Qoder 行内补全`、`行级补全`/`较短补全`/`较长补全`/`超长补全` 或 `触发 Qoder NEXT 编码预测`（英文环境下搜索 `Qoder`）；
3. 右键目标 Action → **Add Keyboard Shortcut** 修改为习惯的组合键即可。

---

### Q3: 右键菜单中没有显示「优化代码 / 生成注释 / 单元测试」？
1. 请确保 IDE 已安装并启用了官方 **Qoder CN (通义灵码)** 插件；
2. 该类右键动作仅在当前处于**有效代码编辑器且有焦点**时展示；
3. 若官方已卸载或当前版本未提供对应委托动作，相关菜单项会自动安全隐藏。

---

### Q4: 官方 Qoder 插件后续自动升级，本插件会受影响吗？

本插件采用**非侵入式伴生设计（Companion Plugin）**与**双命名空间运行时反射兼容内核**，未修改官方任何 jar 包与字节码。只要官方底层服务契约保持兼容即可稳定工作；若官方进行大版本重构，请关注 [GitHub Releases](https://github.com/MirminaMirror/qoder-cn-patch/releases) 更新或提交 Issue。

---

## 📄 免责声明与商标说明 (Disclaimer & Trademarks)

### 免责声明
本项目为独立的第三方开源伴生扩展插件（Companion Plugin），旨在为开发者提供功能自修复与开发体验增强，**与阿里巴巴集团、阿里云计算有限公司或通义灵码（Qoder）官方团队无任何隶属、合作或商业关联**。

本项目基于官方插件运行期公共接口与 IntelliJ Platform 扩展点机制进行声明式交互，不包含、不修改亦不逆向分发任何官方私有源码或二进制执行文件。用户在遵循双方软件许可的前提下自行承担使用本插件的全部风险。

### 商标声明
“通义灵码”、“Qoder”、“Alibaba Cloud”、“阿里云”及相关图形标识均为阿里巴巴集团控股有限公司或其关联公司的注册商标。本项目中提及上述名称与标识仅用于客观描述插件的适用对象、兼容版本与功能定位，不构成对上述商标的商业使用授权或任何官方背书保证。

---

## 📜 开源许可证 (License)

本项目采用 [Apache License 2.0](LICENSE) 协议开源。
