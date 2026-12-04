package com.github.mirminamirror.qoder.cn.patch.configurable

import com.github.mirminamirror.qoder.cn.patch.util.DEFAULT_CARET_COLOR_HEX
import com.github.mirminamirror.qoder.cn.patch.util.normalizeCaretColorHex
import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.openapi.components.service
import com.intellij.util.xmlb.XmlSerializerUtil
import com.intellij.util.xmlb.annotations.OptionTag

/**
 * 伴生补丁插件自身的持久化状态，独立于官方 `CosyPersistentSetting` 存储于 `qoder-cn-patch.xml`。
 *
 * 通过 `@OptionTag` 显式锁定既有 XML 存储键名，保证 `1.0.0–1.0.2` 老版本升级后的用户配置 100% 无损继承。
 *
 * @property isClassicCompletionEnabled 经典行内补全兜底总开关；仅当官方 NEXT 编码预测关闭时生效。
 * @property autoTriggerDebounceDelayMs 自动打字补全在调用官方请求前额外等待的停顿防抖毫秒数（`0` 表示不额外延迟）。
 * @property isCompletionCaretColorEnabled 代码补全时是否改变光标颜色。
 * @property completionCaretColorHex 代码补全时光标的高亮颜色十六进制值（默认 `#FF79C6`）。
 * @property isCompletionCaretBold 代码补全时是否加粗显示光标。
 */
@Service(Service.Level.APP)
@State(name = "QoderPatchState", storages = [Storage("qoder-cn-patch.xml")])
class QoderPatchState : PersistentStateComponent<QoderPatchState> {
  
  @get:OptionTag("classicCompletionEnabled")
  var isClassicCompletionEnabled: Boolean = true
  
  @get:OptionTag("autoTriggerDebounceDelayMs")
  var autoTriggerDebounceDelayMs: Int = DEFAULT_AUTO_TRIGGER_DEBOUNCE_DELAY_MS
  
  @get:OptionTag("completionCaretColorEnabled")
  var isCompletionCaretColorEnabled: Boolean = true
  
  @get:OptionTag("completionCaretColorHex")
  var completionCaretColorHex: String = DEFAULT_CARET_COLOR_HEX
  
  @get:OptionTag("completionCaretBold")
  var isCompletionCaretBold: Boolean = true
  
  override fun getState(): QoderPatchState = this
  
  override fun loadState(state: QoderPatchState) {
    XmlSerializerUtil.copyBean(state, this)
    autoTriggerDebounceDelayMs = autoTriggerDebounceDelayMs.coerceIn(0, MAX_AUTO_TRIGGER_DEBOUNCE_DELAY_MS)
    completionCaretColorHex = completionCaretColorHex.normalizeCaretColorHex()
  }
  
  companion object {
    /** 自动打字补全额外停顿防抖的默认毫秒数（叠加官方内置 `75–500ms` 延迟）。 */
    const val DEFAULT_AUTO_TRIGGER_DEBOUNCE_DELAY_MS: Int = 400
    
    /** 允许配置的最大额外防抖毫秒数。 */
    const val MAX_AUTO_TRIGGER_DEBOUNCE_DELAY_MS: Int = 5000
    
    /**
     * 获取应用级 [QoderPatchState] 持久化配置单例。
     *
     * @return 当前应用容器托管的持久化状态实例。
     */
    @JvmStatic
    fun getInstance(): QoderPatchState = service()
  }
}
