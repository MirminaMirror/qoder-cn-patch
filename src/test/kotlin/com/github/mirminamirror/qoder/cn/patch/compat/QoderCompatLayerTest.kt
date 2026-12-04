package com.github.mirminamirror.qoder.cn.patch.compat

import com.github.mirminamirror.qoder.cn.patch.testutil.IntelliJProxyDoubles
import com.github.mirminamirror.qoder.cn.patch.testutil.QoderBytecodeStubFactory
import com.github.mirminamirror.qoder.cn.patch.testutil.StubEnvironmentSpec
import com.github.mirminamirror.qoder.cn.patch.util.DEFAULT_CARET_COLOR_HEX
import com.github.mirminamirror.qoder.cn.patch.util.DEFAULT_CARET_COLOR_RGB
import com.github.mirminamirror.qoder.cn.patch.util.normalizeCaretColorHex
import com.github.mirminamirror.qoder.cn.patch.util.parseCaretColor
import com.github.mirminamirror.qoder.cn.patch.util.toCaretColorHex
import com.intellij.openapi.application.Application
import com.intellij.openapi.editor.CaretModel
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.openapi.project.Project
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Color
import java.net.URLClassLoader
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * 兼容内核 [QoderReflectionKernel]、三个领域网关和光标颜色扩展函数的单元测试套件。
 */
class QoderCompatLayerTest {
  
  @Test
  fun `legacy 2026_814 dependency resolves real classes settings and enums`() {
    val reflectionKernel = QoderReflectionKernel(
      classLoaderProvider = { QoderCompatLayerTest::class.java.classLoader },
      applicationProvider = { null },
    )
    val settingsGateway = QoderReflectionSettingsGateway(reflectionKernel)
    
    assertEquals(
      "com.alibabacloud.intellij.qoder.common.CosySetting",
      reflectionKernel.resolveClass("common.CosySetting")?.name,
    )
    assertEquals("no", settingsGateway.resolveCompletionLengthLabel(QoderCompletionLengthLevel.No))
    assertEquals("line", settingsGateway.resolveCompletionLengthLabel(QoderCompletionLengthLevel.LineLevel))
    assertEquals("level_1", settingsGateway.resolveCompletionLengthLabel(QoderCompletionLengthLevel.Level1))
    assertEquals("level_2", settingsGateway.resolveCompletionLengthLabel(QoderCompletionLengthLevel.Level2))
    assertEquals("level_3", settingsGateway.resolveCompletionLengthLabel(QoderCompletionLengthLevel.Level3))
    
    val session = settingsGateway.openSettingSession()
    session.isCloudEnabled = true
    session.isAutoTriggerEnabled = false
    session.autoTriggerGenerateLength = "level_2"
    session.manualTriggerGenerateLength = "level_3"
    session.isShowInlineWhenIdeCompletion = true
    session.disableLanguages = listOf("markdown", "yaml")
    
    assertTrue(session.isCloudEnabled)
    assertEquals(false, session.isAutoTriggerEnabled)
    assertEquals("level_2", session.autoTriggerGenerateLength)
    assertEquals("level_3", session.manualTriggerGenerateLength)
    assertTrue(session.isShowInlineWhenIdeCompletion)
    assertEquals(listOf("markdown", "yaml"), session.disableLanguages)
  }
  
  @Test
  fun `modern 2026_1126 namespace routes all completion settings and selection fallback`() {
    val env = QoderBytecodeStubFactory.createEnvironment(
      parentLoader = QoderCompatLayerTest::class.java.classLoader,
      spec = StubEnvironmentSpec(
        basePackage = "com.qoder.intellij",
        hasApplicationServices = true,
        hasProductRuntime = true,
        hasChatButtonMethod = false,
        shouldThrowOnGenerate = false,
      ),
    )
    val reflectionKernel = QoderReflectionKernel(
      classLoaderProvider = { env.classLoader },
      applicationProvider = { null },
    )
    val completion = QoderReflectionCompletionGateway(reflectionKernel)
    val settings = QoderReflectionSettingsGateway(reflectionKernel)
    val selectionFallbackInvoked = AtomicBoolean(false)
    val editorUi = QoderReflectionEditorUiGateway(reflectionKernel) {
      selectionFallbackInvoked.set(true)
      true
    }
    
    assertEquals(
      "com.qoder.intellij.editor.CosyInlayManager",
      reflectionKernel.resolveClass("editor.CosyInlayManager")?.name,
    )
    
    val editor = createDummyEditor()
    val project = createDummyProject()
    
    assertTrue(completion.isEditorAvailable(editor))
    assertTrue(completion.hasCompletionInlays(editor))
    assertTrue(completion.isNextPredictionEnabled())
    assertTrue(completion.isLookupTriggerAllowed(editor))
    assertTrue(completion.checkServiceReady(project, true))
    
    assertTrue(completion.isCosyInlayRenderer(env.newInlayRenderer()))
    assertFalse(completion.isCosyInlayRenderer("plain-renderer"))
    assertFalse(completion.isCosyInlayRenderer(null))
    
    completion.triggerCursorPreCompletion(editor)
    completion.disposeAllInline(editor, QoderInlayDisposeEvent.Typing, null)
    completion.disposeAllInline(editor, QoderInlayDisposeEvent.ChangeCaret, "Left")
    completion.generateInlayPreview(
      editor,
      QoderInlayTriggerEvent.ManualTrigger,
      QoderCompletionTriggerMode.Manual,
      null,
    )
    completion.triggerNextCompletion(editor)
    completion.triggerNextEdit(editor)
    completion.markInlineTriggerTipsShown()
    
    // 2026.917/2026.1126 已删除 showChatButtonAtCaret，绝不能错误回退到 showHintAtCaret
    editorUi.showSelectionChatAtCaret(editor, null)
    assertTrue(selectionFallbackInvoked.get())
    assertFalse(env.recordedCalls().contains("showHintAtCaret"))
    
    val session = settings.openSettingSession()
    session.isCloudEnabled = true
    session.isAutoTriggerEnabled = true
    assertTrue(completion.isAutoTriggerEnabled())
    session.isAutoTriggerEnabled = false
    assertFalse(completion.isAutoTriggerEnabled())
    session.isCloudEnabled = false
    session.isAutoTriggerEnabled = true
    assertFalse(completion.isAutoTriggerEnabled())
    assertTrue(completion.isCompletionTriggerAllowed(editor, 4, 5, "Typing"))
    assertFalse(completion.isCompletionTriggerAllowed(editor, 4, 5, "BLOCK_ME"))
    session.autoTriggerGenerateLength = "line"
    session.manualTriggerGenerateLength = "level_1"
    session.isShowInlineWhenIdeCompletion = false
    session.disableLanguages = listOf("json")
    session.applyToBackend()
    
    val calls = env.recordedCalls()
    assertTrue(calls.contains("triggerCursorPreCompletion"))
    assertTrue(calls.contains("disposeAllInline:2"))
    assertTrue(calls.contains("disposeAllInline:3"))
    assertTrue(calls.contains("generate"))
    assertTrue(calls.contains("triggerNext"))
    assertTrue(calls.contains("nextEditGenerate"))
    assertTrue(calls.contains("updateConfig"))
    assertTrue(calls.contains("triggerExecutor:check"))
    assertEquals("level_2", settings.resolveCompletionLengthLabel(QoderCompletionLengthLevel.Level2))
  }
  
  @Test
  fun `legacy 2026_917 namespace without chat button delegates to selection action`() {
    val env = QoderBytecodeStubFactory.createEnvironment(
      parentLoader = QoderCompatLayerTest::class.java.classLoader,
      spec = StubEnvironmentSpec(
        basePackage = "com.alibabacloud.intellij.qoder",
        hasApplicationServices = true,
        hasProductRuntime = true,
        hasChatButtonMethod = false,
        shouldThrowOnGenerate = false,
      ),
    )
    val reflectionKernel = QoderReflectionKernel(
      classLoaderProvider = { env.classLoader },
      applicationProvider = { null },
    )
    val delegated = AtomicBoolean(false)
    val editorUi = QoderReflectionEditorUiGateway(reflectionKernel) {
      delegated.set(true)
      true
    }
    
    assertEquals(
      "com.alibabacloud.intellij.qoder.common.CosySetting",
      reflectionKernel.resolveClass("common.CosySetting")?.name,
    )
    editorUi.showSelectionChatAtCaret(createDummyEditor(), null)
    assertTrue(delegated.get())
    assertFalse(env.recordedCalls().contains("showHintAtCaret"))
  }
  
  @Test
  fun `legacy 2026_814 with chat button prefers showChatButtonAtCaret`() {
    val env = QoderBytecodeStubFactory.createEnvironment(
      parentLoader = QoderCompatLayerTest::class.java.classLoader,
      spec = StubEnvironmentSpec(
        basePackage = "com.alibabacloud.intellij.qoder",
        hasApplicationServices = true,
        hasProductRuntime = true,
        hasChatButtonMethod = true,
        shouldThrowOnGenerate = false,
      ),
    )
    val reflectionKernel = QoderReflectionKernel(
      classLoaderProvider = { env.classLoader },
      applicationProvider = { null },
    )
    val delegated = AtomicBoolean(false)
    val editorUi = QoderReflectionEditorUiGateway(reflectionKernel) {
      delegated.set(true)
      true
    }
    
    editorUi.showSelectionChatAtCaret(createDummyEditor(), null)
    assertFalse(delegated.get())
    assertTrue(env.recordedCalls().contains("showChatButtonAtCaret"))
  }
  
  @Test
  fun `service lookup falls back from ApplicationServices to ProductRuntime and Application`() {
    val envRuntimeOnly = QoderBytecodeStubFactory.createEnvironment(
      parentLoader = QoderCompatLayerTest::class.java.classLoader,
      spec = StubEnvironmentSpec(
        basePackage = "com.qoder.intellij",
        hasApplicationServices = false,
        hasProductRuntime = true,
        hasChatButtonMethod = false,
        shouldThrowOnGenerate = false,
      ),
    )
    val kernelRuntime = QoderReflectionKernel(
      classLoaderProvider = { envRuntimeOnly.classLoader },
      applicationProvider = { null },
    )
    assertNotNull(kernelRuntime.resolveApplicationService("editor.CosyInlayManager", "inlayManager"))
    
    val envAppOnly = QoderBytecodeStubFactory.createEnvironment(
      parentLoader = QoderCompatLayerTest::class.java.classLoader,
      spec = StubEnvironmentSpec(
        basePackage = "com.qoder.intellij",
        hasApplicationServices = false,
        hasProductRuntime = false,
        hasChatButtonMethod = false,
        shouldThrowOnGenerate = false,
      ),
    )
    val expectedManager = envAppOnly.newInlayManager()
    val managerInterface = envAppOnly.loadRelativeClass("editor.CosyInlayManager")
    val appStub = createStubApplication(mapOf(managerInterface to expectedManager))
    val kernelApp = QoderReflectionKernel(
      classLoaderProvider = { envAppOnly.classLoader },
      applicationProvider = { appStub },
    )
    assertSame(expectedManager, kernelApp.resolveApplicationService("editor.CosyInlayManager", "inlayManager"))
  }
  
  @Test
  fun `negative caching avoids repeated ClassLoader lookups and clearCaches resets state`() {
    val lookupCounter = AtomicInteger(0)
    val emptyLoader = object : URLClassLoader(emptyArray(), null) {
      override fun findClass(name: String): Class<*> {
        lookupCounter.incrementAndGet()
        throw ClassNotFoundException(name)
      }
    }
    val reflectionKernel = QoderReflectionKernel(
      classLoaderProvider = { emptyLoader },
      applicationProvider = { null },
    )
    
    assertNull(reflectionKernel.resolveClass("missing.Service"))
    val countAfterFirstProbe = lookupCounter.get()
    assertTrue(countAfterFirstProbe >= 2)
    
    // 第二次解析应直接命中负向缓存，不再穿透到 ClassLoader
    assertNull(reflectionKernel.resolveClass("missing.Service"))
    assertEquals(countAfterFirstProbe, lookupCounter.get())
    
    reflectionKernel.clearCaches()
    assertNull(reflectionKernel.resolveClass("missing.Service"))
    assertTrue(lookupCounter.get() > countAfterFirstProbe)
  }
  
  @Test(expected = ProcessCanceledException::class)
  fun `invocation target ProcessCanceledException is rethrown without swallowing`() {
    val env = QoderBytecodeStubFactory.createEnvironment(
      parentLoader = QoderCompatLayerTest::class.java.classLoader,
      spec = StubEnvironmentSpec(
        basePackage = "com.qoder.intellij",
        hasApplicationServices = true,
        hasProductRuntime = true,
        hasChatButtonMethod = false,
        shouldThrowOnGenerate = true,
      ),
    )
    val reflectionKernel = QoderReflectionKernel(
      classLoaderProvider = { env.classLoader },
      applicationProvider = { null },
    )
    val completion = QoderReflectionCompletionGateway(reflectionKernel)
    completion.generateInlayPreview(
      createDummyEditor(),
      QoderInlayTriggerEvent.Typing,
      QoderCompletionTriggerMode.Auto,
      null,
    )
  }
  
  @Test
  fun `missing runtime degrades safely across gateways and caret color util normalizes hex`() {
    val emptyLoader = URLClassLoader(emptyArray(), null)
    val reflectionKernel = QoderReflectionKernel(
      classLoaderProvider = { emptyLoader },
      applicationProvider = { null },
    )
    val completion = QoderReflectionCompletionGateway(reflectionKernel)
    val settings = QoderReflectionSettingsGateway(reflectionKernel)
    
    assertNull(reflectionKernel.resolveClass("editor.CosyInlayManager"))
    assertFalse(completion.isNextPredictionEnabled())
    assertFalse(completion.isCosyInlayRenderer(Any()))
    assertEquals("no", settings.resolveCompletionLengthLabel(QoderCompletionLengthLevel.No))
    
    val session = settings.openSettingSession()
    assertFalse(session.isCloudEnabled)
    assertNull(session.isAutoTriggerEnabled)
    assertNull(session.autoTriggerGenerateLength)
    assertNull(session.manualTriggerGenerateLength)
    assertFalse(session.isShowInlineWhenIdeCompletion)
    assertEquals(emptyList<String>(), session.disableLanguages)
    session.isCloudEnabled = true
    session.applyToBackend()
    
    assertEquals(0x123456, "#123456".parseCaretColor().rgb and 0xFFFFFF)
    assertEquals(
      DEFAULT_CARET_COLOR_RGB,
      "not-a-color".parseCaretColor().rgb and 0xFFFFFF,
    )
    assertEquals("#ABCDEF", Color(0xAB, 0xCD, 0xEF).toCaretColorHex())
    assertEquals(DEFAULT_CARET_COLOR_HEX, (null as Color?).toCaretColorHex())
    assertEquals("#00FF88", "00ff88".normalizeCaretColorHex())
    assertEquals(DEFAULT_CARET_COLOR_HEX, "bad".normalizeCaretColorHex())
  }
  
  @Test
  fun `reflection kernel rejects mismatched expectedReturnType at lookup time`() {
    val env = QoderBytecodeStubFactory.createEnvironment(
      parentLoader = QoderCompatLayerTest::class.java.classLoader,
      spec = StubEnvironmentSpec(
        basePackage = "com.qoder.intellij",
        hasApplicationServices = true,
        hasProductRuntime = true,
        hasChatButtonMethod = false,
        shouldThrowOnGenerate = false,
      ),
    )
    val reflectionKernel = QoderReflectionKernel(
      classLoaderProvider = { env.classLoader },
      applicationProvider = { null },
    )
    
    val validStaticMethod = reflectionKernel.resolveTypedStaticMethod(
      relativeClassName = "editor.inline.InlineEditUtil",
      methodName = "isEnableNEXT",
      parameterTypes = emptyArray(),
      expectedReturnType = Boolean::class.java,
    )
    assertNotNull(validStaticMethod)
    assertEquals(true, validStaticMethod?.invoke())
    assertNull(
      reflectionKernel.resolveTypedStaticMethod(
        relativeClassName = "editor.inline.InlineEditUtil",
        methodName = "isEnableNEXT",
        parameterTypes = emptyArray(),
        expectedReturnType = String::class.java,
      ),
    )
    
    val enumEntry = reflectionKernel.resolveEnumConstant(
      "search.enums.CompletionGenerateLengthLevelEnum",
      QoderCompletionLengthLevel.Level2.upstreamName,
    )
    assertNotNull(enumEntry)
    assertNull(
      reflectionKernel.resolveTypedInstanceMethod(
        target = enumEntry?.constant,
        methodName = "getLabel",
        parameterTypes = emptyArray(),
        expectedReturnType = Boolean::class.java,
      ),
    )
    val getLabelMethod = reflectionKernel.resolveTypedInstanceMethod(
      target = enumEntry?.constant,
      methodName = "getLabel",
      parameterTypes = emptyArray(),
      expectedReturnType = String::class.java,
    )
    assertEquals("level_2", getLabelMethod?.invoke())
    
    val boxedBoolMethod = reflectionKernel.resolveTypedStaticMethod(
      relativeClassName = "editor.inline.InlineEditUtil",
      methodName = "isEnableNEXT",
      parameterTypes = emptyArray(),
      expectedReturnType = Boolean::class.javaObjectType,
    )
    assertNotNull(boxedBoolMethod)
    assertEquals(true, boxedBoolMethod?.invoke())
    
    val disposeEventEnum = requireNotNull(
      reflectionKernel.resolveEnumConstant(
        "editor.model.InlayDisposeEventEnum",
        QoderInlayDisposeEvent.Typing.upstreamName,
      ),
    )
    assertNotNull(
      reflectionKernel.resolveTypedStaticMethod(
        relativeClassName = "editor.inline.InlineEditUtil",
        methodName = "disposeAllInline",
        parameterTypes = arrayOf(Editor::class.java, disposeEventEnum.enumClass),
        expectedReturnType = Void.TYPE,
      ),
    )
    assertNull(
      reflectionKernel.resolveTypedStaticMethod(
        relativeClassName = "editor.inline.InlineEditUtil",
        methodName = "disposeAllInline",
        parameterTypes = arrayOf(Editor::class.java, disposeEventEnum.enumClass),
        expectedReturnType = Any::class.java,
      ),
    )
    assertNull(
      reflectionKernel.resolveTypedStaticMethod(
        relativeClassName = "editor.inline.InlineEditUtil",
        methodName = "disposeAllInline",
        parameterTypes = arrayOf(Editor::class.java, disposeEventEnum.enumClass),
        expectedReturnType = Void::class.java,
      ),
    )
    
    assertNotNull(reflectionKernel.resolveStaticFieldValue("core.Cosy", "INSTANCE"))
    assertNull(reflectionKernel.resolveStaticFieldValue("core.Cosy", "NON_EXISTENT_FIELD"))
    assertNull(
      reflectionKernel.resolveEnumConstant(
        "search.enums.CompletionGenerateLengthLevelEnum",
        "NON_EXISTENT_ENUM",
      ),
    )
  }
  
  @Test
  fun `generateInlayPreview unconditionally forces configured auto and manual length across namespaces`() {
    for (basePackage in listOf("com.qoder.intellij", "com.alibabacloud.intellij.qoder")) {
      val (env, settings, completion) = createGatewayHarness(basePackage)
      val session = settings.openSettingSession()
      val editor = createDummyEditor()
      
      // 1. 未设置或设置为 no 时回退为 defaultConfig
      completion.generateInlayPreview(editor, QoderInlayTriggerEvent.Typing, QoderCompletionTriggerMode.Auto, null)
      session.autoTriggerGenerateLength = "no"
      completion.generateInlayPreview(editor, QoderInlayTriggerEvent.Typing, QoderCompletionTriggerMode.Auto, null)
      
      // 2. 配置为有效长度后，无条件通过 customConfig 强制透传对应长度枚举
      session.autoTriggerGenerateLength = "level_3"
      completion.generateInlayPreview(editor, QoderInlayTriggerEvent.Typing, QoderCompletionTriggerMode.Auto, null)
      session.autoTriggerGenerateLength = "line"
      completion.generateInlayPreview(editor, QoderInlayTriggerEvent.Typing, QoderCompletionTriggerMode.Auto, null)
      session.manualTriggerGenerateLength = "level_2"
      completion.generateInlayPreview(
        editor,
        QoderInlayTriggerEvent.ManualTrigger,
        QoderCompletionTriggerMode.Manual,
        null,
      )
      
      assertEquals(
        listOf(
          "generate",
          "generate",
          "generate",
          "generate:force:level_3",
          "generate",
          "generate:force:line",
          "generate",
          "generate:force:level_2",
        ),
        env.recordedCalls().filter { it.startsWith("generate") },
      )
    }
  }
  
  @Test
  fun `generateInlayPreview honors explicit lengthLevelOverride regardless of configured setting`() {
    for (basePackage in listOf("com.qoder.intellij", "com.alibabacloud.intellij.qoder")) {
      val (env, settings, completion) = createGatewayHarness(basePackage)
      val session = settings.openSettingSession()
      session.manualTriggerGenerateLength = "level_1"
      val editor = createDummyEditor()
      
      for (level in listOf(
        QoderCompletionLengthLevel.LineLevel,
        QoderCompletionLengthLevel.Level1,
        QoderCompletionLengthLevel.Level2,
        QoderCompletionLengthLevel.Level3,
      )) {
        completion.generateInlayPreview(
          editor = editor,
          triggerEvent = QoderInlayTriggerEvent.ManualTrigger,
          triggerMode = QoderCompletionTriggerMode.Manual,
          lengthLevelOverride = level,
        )
      }
      
      assertEquals(
        listOf(
          "generate",
          "generate:force:line",
          "generate",
          "generate:force:level_1",
          "generate",
          "generate:force:level_2",
          "generate",
          "generate:force:level_3",
        ),
        env.recordedCalls().filter { it.startsWith("generate") },
      )
    }
  }
  
  private fun createGatewayHarness(
    basePackage: String,
  ): Triple<QoderBytecodeStubFactory.SimulatedQoderEnvironment, QoderSettingsGateway, QoderCompletionGateway> {
    val env = QoderBytecodeStubFactory.createEnvironment(
      parentLoader = QoderCompatLayerTest::class.java.classLoader,
      spec = StubEnvironmentSpec(
        basePackage = basePackage,
        hasApplicationServices = true,
        hasProductRuntime = true,
        hasChatButtonMethod = false,
        shouldThrowOnGenerate = false,
      ),
    )
    val reflectionKernel = QoderReflectionKernel(
      classLoaderProvider = { env.classLoader },
      applicationProvider = { null },
    )
    return Triple(
      env,
      QoderReflectionSettingsGateway(reflectionKernel),
      QoderReflectionCompletionGateway(reflectionKernel),
    )
  }
  
  private fun createDummyEditor(): Editor {
    val caretModel = IntelliJProxyDoubles.createProxy<CaretModel> { method, _ ->
      when (method.name) {
        "getOffset" -> 7
        else -> IntelliJProxyDoubles.unhandled
      }
    }
    return IntelliJProxyDoubles.createProxy { method, _ ->
      when (method.name) {
        "getCaretModel" -> caretModel
        else -> IntelliJProxyDoubles.unhandled
      }
    }
  }
  
  private fun createDummyProject(): Project = IntelliJProxyDoubles.createProxy { _, _ ->
    IntelliJProxyDoubles.unhandled
  }
  
  private fun createStubApplication(services: Map<Class<*>, Any>): Application =
    IntelliJProxyDoubles.createProxy { method, args ->
      when (method.name) {
        "getService" -> args.firstOrNull()?.let { services[it] }
        else -> IntelliJProxyDoubles.unhandled
      }
    }
}
