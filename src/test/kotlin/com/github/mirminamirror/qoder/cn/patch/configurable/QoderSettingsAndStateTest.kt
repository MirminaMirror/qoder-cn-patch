package com.github.mirminamirror.qoder.cn.patch.configurable

import com.github.mirminamirror.qoder.cn.patch.compat.QoderCompletionLengthLevel
import com.github.mirminamirror.qoder.cn.patch.compat.QoderCosySettingSession
import com.github.mirminamirror.qoder.cn.patch.compat.QoderSettingsGateway
import com.intellij.configurationStore.deserialize
import com.intellij.configurationStore.serialize
import com.intellij.openapi.util.JDOMUtil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [QoderPatchState] 存量 XML 兼容性与 [QoderCompletionSettingsModel] 映射单元测试。
 */
class QoderSettingsAndStateTest {
  
  @Test
  fun `patch state preserves legacy XML option names across serialize and loadState`() {
    val legacyXml = """
      <QoderPatchState>
        <option name="classicCompletionEnabled" value="false" />
        <option name="completionCaretColorEnabled" value="false" />
        <option name="completionCaretColorHex" value="00aaff" />
        <option name="completionCaretBold" value="false" />
      </QoderPatchState>
    """.trimIndent()
    
    val element = JDOMUtil.load(legacyXml)
    val deserialized = element.deserialize(QoderPatchState::class.java)
    val target = QoderPatchState()
    target.loadState(deserialized)
    
    assertFalse(target.isClassicCompletionEnabled)
    assertEquals(QoderPatchState.DEFAULT_AUTO_TRIGGER_DEBOUNCE_DELAY_MS, target.autoTriggerDebounceDelayMs)
    assertFalse(target.isCompletionCaretColorEnabled)
    assertEquals("#00AAFF", target.completionCaretColorHex)
    assertFalse(target.isCompletionCaretBold)
    
    val serialized = JDOMUtil.write(requireNotNull(serialize(target)))
    assertTrue(serialized.contains("name=\"classicCompletionEnabled\""))
    assertTrue(serialized.contains("name=\"completionCaretColorEnabled\""))
    assertTrue(serialized.contains("name=\"completionCaretColorHex\""))
    assertTrue(serialized.contains("name=\"completionCaretBold\""))
    
    val outOfRangeNegative = QoderPatchState().apply { autoTriggerDebounceDelayMs = -100 }
    target.loadState(outOfRangeNegative)
    assertEquals(0, target.autoTriggerDebounceDelayMs)
    
    val outOfRangeTooLarge = QoderPatchState().apply { autoTriggerDebounceDelayMs = 99999 }
    target.loadState(outOfRangeTooLarge)
    assertEquals(QoderPatchState.MAX_AUTO_TRIGGER_DEBOUNCE_DELAY_MS, target.autoTriggerDebounceDelayMs)
  }
  
  @Test
  fun `patch state loadState normalizes invalid hex to default`() {
    val corrupted = QoderPatchState().apply {
      completionCaretColorHex = "not-valid-hex"
    }
    val target = QoderPatchState()
    target.loadState(corrupted)
    assertEquals("#FF79C6", target.completionCaretColorHex)
  }
  
  @Test
  fun `completion settings model handles auto manual length and disabled languages`() {
    val session = FakeCosySettingSession()
    val model = QoderCompletionSettingsModel(FakeSettingsGateway(session))
    
    assertEquals("level_1", model.currentAutoLengthKey(session))
    assertEquals("level_2", model.currentManualLengthKey(session))
    
    // 选择关闭自动触发时，isAutoTriggerEnabled 置 false，不覆盖原长度偏好
    session.autoTriggerGenerateLength = "level_3"
    model.applyAutoLengthOption(session, model.autoLengthOptions.last())
    assertEquals(false, session.isAutoTriggerEnabled)
    assertEquals("no", model.currentAutoLengthKey(session))
    assertEquals("level_3", session.autoTriggerGenerateLength)
    
    // 重新选择有效长度时，恢复自动触发并写入目标长度
    val shortOption = model.autoLengthOptions.first { it.key == "level_1" }
    model.applyAutoLengthOption(session, shortOption)
    assertEquals(true, session.isAutoTriggerEnabled)
    assertEquals("level_1", session.autoTriggerGenerateLength)
    
    // 手动长度与语言列表格式化/去重解析
    val xlongOption = model.manualLengthOptions.first { it.key == "level_3" }
    model.applyManualLengthOption(session, xlongOption)
    assertEquals("level_3", session.manualTriggerGenerateLength)
    
    assertEquals("java,kotlin", model.formatDisabledLanguages(listOf("java", "kotlin")))
    assertEquals(
      listOf("java", "kotlin", "python"),
      model.parseDisabledLanguages(" java , kotlin , , java , python "),
    )
  }
  
  private class FakeCosySettingSession : QoderCosySettingSession {
    override var isCloudEnabled: Boolean = true
    override var isAutoTriggerEnabled: Boolean? = null
    override var autoTriggerGenerateLength: String? = null
    override var manualTriggerGenerateLength: String? = null
    override var isShowInlineWhenIdeCompletion: Boolean = false
    override var disableLanguages: List<String> = emptyList()
    override fun applyToBackend() {}
  }
  
  private class FakeSettingsGateway(
    private val session: QoderCosySettingSession,
  ) : QoderSettingsGateway {
    override fun openSettingSession(): QoderCosySettingSession = session
    override fun resolveCompletionLengthLabel(level: QoderCompletionLengthLevel): String = level.defaultLabel
  }
}
