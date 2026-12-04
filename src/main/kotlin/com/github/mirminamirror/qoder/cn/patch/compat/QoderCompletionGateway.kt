package com.github.mirminamirror.qoder.cn.patch.compat

import com.intellij.openapi.editor.Editor
import com.intellij.openapi.project.Project

/**
 * 官方 Qoder 行内补全与 Inlay 生命周期控制网关。
 *
 * 屏蔽不同官方版本的包路径与签名变化；官方服务未就绪或类型不匹配时所有操作均应安全降级，
 * 不向调用方抛出反射异常。
 */
interface QoderCompletionGateway {
  
  /**
   * 判断指定编辑器是否支持官方行内补全。
   *
   * 上游实现要求在 EDT 线程调用。
   *
   * @param editor 目标编辑器；为 null 时返回 false。
   * @return 允许展示行内补全时返回 true。
   */
  fun isEditorAvailable(editor: Editor?): Boolean
  
  /**
   * 判断指定编辑器当前是否存在未销毁的官方行内补全 Inlay。
   *
   * @param editor 目标编辑器；为 null 时返回 false。
   * @return 至少存在一个补全 Inlay 时返回 true。
   */
  fun hasCompletionInlays(editor: Editor?): Boolean
  
  /**
   * 判断 Inlay 渲染器实例是否由官方 Qoder 补全生成。
   *
   * @param renderer 待识别的渲染器对象。
   * @return 属于官方 `CosyInlayRenderer` 子类或实现时返回 true。
   */
  fun isCosyInlayRenderer(renderer: Any?): Boolean
  
  /**
   * 查询官方 NEXT 编码预测是否处于启用状态。
   *
   * @return 已开启时返回 true；未就绪或不可用时安全返回 false。
   */
  fun isNextPredictionEnabled(): Boolean
  
  /**
   * 判断代码补全弹窗（Lookup）展示期间是否允许同时触发行内补全。
   *
   * @param editor 当前活动编辑器。
   * @return 允许触发时返回 true。
   */
  fun isLookupTriggerAllowed(editor: Editor): Boolean
  
  /**
   * 查询官方云端补全及自动触发开关当前是否允许自动发起补全。
   *
   * @return 云端与自动触发均启用（或无法探测）时返回 true。
   */
  fun isAutoTriggerEnabled(): Boolean
  
  /**
   * 调用官方 `TriggerExecutorFactory.getCompletionExecutor()` 校验当前上下文是否适合自动触发补全。
   *
   * @param editor 当前活动编辑器。
   * @param oldOffset 命令开始前的光标偏移量。
   * @param newOffset 命令结束后的光标偏移量。
   * @param commandName 命令显示名称。
   * @return 官方校验器链放行（或组件不可用）时返回 true；任一校验器拦截时返回 false。
   */
  fun isCompletionTriggerAllowed(
    editor: Editor,
    oldOffset: Int,
    newOffset: Int,
    commandName: String,
  ): Boolean
  
  /**
   * 通知官方侧按当前光标位置预热上下文补全缓存。
   *
   * @param editor 当前活动编辑器。
   */
  fun triggerCursorPreCompletion(editor: Editor)
  
  /**
   * 按指定释放事件与可选编辑器命令名称清理既有行内补全浮层。
   *
   * @param editor 目标编辑器。
   * @param event 触发清理的事件类型。
   * @param commandName 当前执行的编辑器命令名称；无需传递时为 null。
   */
  fun disposeAllInline(
    editor: Editor,
    event: QoderInlayDisposeEvent,
    commandName: String?,
  )
  
  /**
   * 向官方补全管线发起行内补全预览请求，支持显式指定生成长度等级。
   *
   * @param editor 目标编辑器。
   * @param triggerEvent 本次补全的触发事件来源。
   * @param triggerMode 触发模式（自动或手动）。
   * @param lengthLevelOverride 显式指定的生成长度等级；为 null 时读取官方设置中的配置长度。
   */
  fun generateInlayPreview(
    editor: Editor,
    triggerEvent: QoderInlayTriggerEvent,
    triggerMode: QoderCompletionTriggerMode,
    lengthLevelOverride: QoderCompletionLengthLevel?,
  )
  
  /**
   * 在采纳当前补全结果后调度下一行连环预测。
   *
   * @param editor 目标编辑器。
   */
  fun triggerNextCompletion(editor: Editor)
  
  /**
   * 绕过官方 `isEnableNEXT` 门控直接发起一次 NEXT 编码预测请求（`NewNesRequestBuilder.generate`）。
   *
   * @param editor 目标编辑器。
   */
  fun triggerNextEdit(editor: Editor)
  
  /**
   * 校验并尝试恢复官方语言服务连接就绪状态。
   *
   * @param project 当前工程上下文。
   * @param shouldShowTip 服务未就绪时是否向用户弹出引导提示。
   * @return 语言服务已就绪时返回 true。
   */
  fun checkServiceReady(project: Project, shouldShowTip: Boolean): Boolean
  
  /**
   * 将官方行内触发引导提示标记为已展示，防止重复提示。
   */
  fun markInlineTriggerTipsShown()
}

/**
 * 基于双命名空间反射内核的 [QoderCompletionGateway] 生产实现。
 *
 * @param reflectionKernel 上游反射内核。
 */
class QoderReflectionCompletionGateway(
  private val reflectionKernel: QoderReflectionKernel,
) : QoderCompletionGateway {
  
  override fun isEditorAvailable(editor: Editor?): Boolean =
    editor.invokeInlayManagerPredicate("isAvailable")
  
  override fun hasCompletionInlays(editor: Editor?): Boolean =
    editor.invokeInlayManagerPredicate("hasCompletionInlays")
  
  override fun isCosyInlayRenderer(renderer: Any?): Boolean {
    if (renderer == null) return false
    val rendererClass = reflectionKernel.resolveClass("editor.CosyInlayRenderer") ?: return false
    return rendererClass.isInstance(renderer)
  }
  
  override fun isNextPredictionEnabled(): Boolean =
    reflectionKernel.resolveTypedStaticMethod(
      relativeClassName = "editor.inline.InlineEditUtil",
      methodName = "isEnableNEXT",
      parameterTypes = emptyArray(),
      expectedReturnType = Boolean::class.java,
    )?.invoke() == true
  
  override fun isLookupTriggerAllowed(editor: Editor): Boolean =
    reflectionKernel.resolveTypedStaticMethod(
      relativeClassName = "util.CompletionUtil",
      methodName = "isTriggerWhenLookup",
      parameterTypes = arrayOf(Editor::class.java),
      expectedReturnType = Boolean::class.java,
    )?.invoke(editor) == true
  
  override fun isAutoTriggerEnabled(): Boolean {
    val persistent =
      reflectionKernel.resolveApplicationService("ui.config.CosyPersistentSetting", "persistentSetting")
      ?: return true
    val setting = reflectionKernel.resolveInstanceMethod(persistent, "getState", emptyArray())?.invoke() ?: return true
    val cosySettingClass = reflectionKernel.resolveClass("common.CosySetting") ?: return true
    if (!cosySettingClass.isInstance(setting)) return true
    val autoMode = reflectionKernel.resolveEnumConstant(
      relativeEnumName = "search.enums.CompletionTriggerModeEnum",
      constantName = "AUTO",
    ) ?: return true
    val method = reflectionKernel.resolveTypedInstanceMethod(
      target = persistent,
      methodName = "isEnableCloudCompletion",
      parameterTypes = arrayOf(cosySettingClass, autoMode.enumClass),
      expectedReturnType = Boolean::class.java,
    ) ?: return true
    return method.invoke(setting, autoMode.constant) != false
  }
  
  override fun isCompletionTriggerAllowed(
    editor: Editor,
    oldOffset: Int,
    newOffset: Int,
    commandName: String,
  ): Boolean {
    val executor = reflectionKernel.resolveStaticMethod(
      relativeClassName = "completion.trigger.TriggerExecutorFactory",
      methodName = "getCompletionExecutor",
      parameterTypes = emptyArray(),
    )?.invoke() ?: return true
    val contextClass = reflectionKernel.resolveClass("completion.trigger.TriggerCheckContext") ?: return true
    val context = reflectionKernel.instantiate("completion.trigger.TriggerCheckContext") ?: return true
    val isContextPopulated =
      invokeTriggerContextSetter(context, "setEditor", Editor::class.java, editor) &&
      invokeTriggerContextSetter(context, "setOldOffset", Int::class.java, oldOffset) &&
      invokeTriggerContextSetter(context, "setNewOffset", Int::class.java, newOffset) &&
      invokeTriggerContextSetter(context, "setCommandName", String::class.java, commandName)
    if (!isContextPopulated) return true
    
    val checkMethod = reflectionKernel.resolveTypedInstanceMethod(
      target = executor,
      methodName = "check",
      parameterTypes = arrayOf(contextClass, Boolean::class.java),
      expectedReturnType = Boolean::class.java,
    ) ?: return true
    return checkMethod.invoke(context, true) != false
  }
  
  override fun triggerCursorPreCompletion(editor: Editor) {
    reflectionKernel.resolveTypedStaticMethod(
      relativeClassName = "util.CompletionUtil",
      methodName = "triggerCursorPreCompletion",
      parameterTypes = arrayOf(Editor::class.java),
      expectedReturnType = Void.TYPE,
    )?.invoke(editor)
  }
  
  override fun disposeAllInline(
    editor: Editor,
    event: QoderInlayDisposeEvent,
    commandName: String?,
  ) {
    val eventEntry = reflectionKernel.resolveEnumConstant(
      "editor.model.InlayDisposeEventEnum",
      event.upstreamName,
    ) ?: return
    
    if (commandName == null) {
      reflectionKernel.resolveTypedStaticMethod(
        relativeClassName = "editor.inline.InlineEditUtil",
        methodName = "disposeAllInline",
        parameterTypes = arrayOf(Editor::class.java, eventEntry.enumClass),
        expectedReturnType = Void.TYPE,
      )?.invoke(editor, eventEntry.constant)
    } else {
      reflectionKernel.resolveTypedStaticMethod(
        relativeClassName = "editor.inline.InlineEditUtil",
        methodName = "disposeAllInline",
        parameterTypes = arrayOf(Editor::class.java, eventEntry.enumClass, String::class.java),
        expectedReturnType = Void.TYPE,
      )?.invoke(editor, eventEntry.constant, commandName)
    }
  }
  
  override fun generateInlayPreview(
    editor: Editor,
    triggerEvent: QoderInlayTriggerEvent,
    triggerMode: QoderCompletionTriggerMode,
    lengthLevelOverride: QoderCompletionLengthLevel?,
  ) {
    val configClass = reflectionKernel.resolveClass("editor.model.CompletionTriggerConfig") ?: return
    val eventEntry = reflectionKernel.resolveEnumConstant(
      "editor.model.InlayTriggerEventEnum",
      triggerEvent.upstreamName,
    ) ?: return
    val modeEntry = reflectionKernel.resolveEnumConstant(
      "search.enums.CompletionTriggerModeEnum",
      triggerMode.upstreamName,
    ) ?: return
    
    val config = buildTriggerConfig(
      triggerMode = triggerMode,
      eventEntry = eventEntry,
      lengthLevelOverride = lengthLevelOverride,
    ) ?: return
    
    val request = reflectionKernel.resolveStaticMethod(
      relativeClassName = "editor.request.InlayPreviewRequest",
      methodName = "build",
      parameterTypes = emptyArray(),
    )?.invoke() ?: return
    
    reflectionKernel.resolveTypedInstanceMethod(
      target = request,
      methodName = "generate",
      parameterTypes = arrayOf(configClass, Editor::class.java, modeEntry.enumClass),
      expectedReturnType = Void.TYPE,
    )?.invoke(config, editor, modeEntry.constant)
  }
  
  override fun triggerNextCompletion(editor: Editor) {
    val request = reflectionKernel.resolveStaticMethod(
      relativeClassName = "editor.request.NextCompletionRequest",
      methodName = "build",
      parameterTypes = emptyArray(),
    )?.invoke() ?: return
    
    reflectionKernel.resolveTypedInstanceMethod(
      target = request,
      methodName = "triggerNext",
      parameterTypes = arrayOf(Editor::class.java),
      expectedReturnType = Void.TYPE,
    )?.invoke(editor)
  }
  
  override fun triggerNextEdit(editor: Editor) {
    val builder = reflectionKernel.resolveStaticMethod(
      relativeClassName = "editor.request.NewNesRequestBuilder",
      methodName = "build",
      parameterTypes = emptyArray(),
    )?.invoke() ?: return
    val modeEntry = reflectionKernel.resolveEnumConstant(
      relativeEnumName = "search.enums.InlineTriggerModeEnum",
      constantName = "TYPING",
    ) ?: return
    val offset = editor.caretModel.offset
    reflectionKernel.resolveTypedInstanceMethod(
      target = builder,
      methodName = "generate",
      parameterTypes = arrayOf(Editor::class.java, Int::class.java, modeEntry.enumClass),
      expectedReturnType = Void.TYPE,
    )?.invoke(editor, offset, modeEntry.constant)
  }
  
  override fun checkServiceReady(project: Project, shouldShowTip: Boolean): Boolean {
    val cosyInstance = reflectionKernel.resolveStaticFieldValue("core.Cosy", "INSTANCE") ?: return false
    return reflectionKernel.resolveTypedInstanceMethod(
      target = cosyInstance,
      methodName = "checkCosy",
      parameterTypes = arrayOf(Project::class.java, Boolean::class.java),
      expectedReturnType = Boolean::class.java,
    )?.invoke(project, shouldShowTip) == true
  }
  
  override fun markInlineTriggerTipsShown() {
    val persistent =
      reflectionKernel.resolveApplicationService("ui.config.CosyPersistentSetting", "persistentSetting") ?: return
    val setting = reflectionKernel.resolveInstanceMethod(persistent, "getState", emptyArray())?.invoke() ?: return
    reflectionKernel.resolveTypedInstanceMethod(
      target = setting,
      methodName = "setShowInlineTriggerTips",
      parameterTypes = arrayOf(Boolean::class.java),
      expectedReturnType = Void.TYPE,
    )?.invoke(false)
  }
  
  private fun invokeTriggerContextSetter(
    target: Any,
    methodName: String,
    parameterType: Class<*>,
    value: Any,
  ): Boolean {
    val setter = reflectionKernel.resolveTypedInstanceMethod(
      target = target,
      methodName = methodName,
      parameterTypes = arrayOf(parameterType),
      expectedReturnType = Void.TYPE,
    ) ?: return false
    setter.invoke(value)
    return true
  }
  
  private fun buildTriggerConfig(
    triggerMode: QoderCompletionTriggerMode,
    eventEntry: QoderReflectionKernel.EnumConstantResult,
    lengthLevelOverride: QoderCompletionLengthLevel?,
  ): Any? {
    // 严格遵守显式指定或用户配置的长度，绕过上游 InlayPreviewRequest.configGenerateLength 的上下文降级覆盖
    val targetLevel = lengthLevelOverride?.takeUnless { it == QoderCompletionLengthLevel.No }
                      ?: resolveConfiguredLengthLevel(triggerMode)
    if (targetLevel != null) {
      val customConfig = createCustomTriggerConfig(targetLevel, eventEntry)
      if (customConfig != null) {
        return customConfig
      }
    }
    return reflectionKernel.resolveStaticMethod(
      relativeClassName = "editor.model.CompletionTriggerConfig",
      methodName = "defaultConfig",
      parameterTypes = arrayOf(eventEntry.enumClass),
    )?.invoke(eventEntry.constant)
  }
  
  private fun createCustomTriggerConfig(
    lengthLevel: QoderCompletionLengthLevel,
    eventEntry: QoderReflectionKernel.EnumConstantResult,
  ): Any? {
    val lengthEntry = reflectionKernel.resolveEnumConstant(
      relativeEnumName = "search.enums.CompletionGenerateLengthLevelEnum",
      constantName = lengthLevel.upstreamName,
    ) ?: return null
    return reflectionKernel.resolveStaticMethod(
      relativeClassName = "editor.model.CompletionTriggerConfig",
      methodName = "customConfig",
      parameterTypes = arrayOf(lengthEntry.enumClass, eventEntry.enumClass),
    )?.invoke(lengthEntry.constant, eventEntry.constant)
  }
  
  private fun resolveConfiguredLengthLevel(
    triggerMode: QoderCompletionTriggerMode,
  ): QoderCompletionLengthLevel? {
    val persistent =
      reflectionKernel.resolveApplicationService("ui.config.CosyPersistentSetting", "persistentSetting")
      ?: return null
    val setting = reflectionKernel.resolveInstanceMethod(persistent, "getState", emptyArray())?.invoke() ?: return null
    val params = reflectionKernel.resolveInstanceMethod(setting, "getParameter", emptyArray())?.invoke() ?: return null
    val cloud = reflectionKernel.resolveInstanceMethod(params, "getCloud", emptyArray())?.invoke() ?: return null
    val triggerGetterName = when (triggerMode) {
      QoderCompletionTriggerMode.Auto -> "getAutoTrigger"
      QoderCompletionTriggerMode.Manual -> "getManualTrigger"
    }
    val trigger =
      reflectionKernel.resolveInstanceMethod(cloud, triggerGetterName, emptyArray())?.invoke() ?: return null
    val rawLabel =
      reflectionKernel.resolveInstanceMethod(trigger, "getGenerateLength", emptyArray())?.invoke() as? String
    val level = QoderCompletionLengthLevel.fromLabel(rawLabel)
    return if (level == null || level == QoderCompletionLengthLevel.No) null else level
  }
  
  private fun Editor?.invokeInlayManagerPredicate(methodName: String): Boolean {
    val editor = this@invokeInlayManagerPredicate ?: return false
    val manager = reflectionKernel.resolveApplicationService("editor.CosyInlayManager", "inlayManager") ?: return false
    return reflectionKernel.resolveTypedInstanceMethod(
      target = manager,
      methodName = methodName,
      parameterTypes = arrayOf(Editor::class.java),
      expectedReturnType = Boolean::class.java,
    )?.invoke(editor) == true
  }
}

/**
 * 官方 `InlayDisposeEventEnum` 枚举的强类型镜像。
 *
 * @property upstreamName 对应的官方枚举常量名。
 */
enum class QoderInlayDisposeEvent(val upstreamName: String) {
  Typing("TYPING"),
  ChangeCaret("CHANGE_CARET"),
  TriggerAction("TRIGGER_ACTION"),
}

/**
 * 官方 `InlayTriggerEventEnum` 枚举的强类型镜像。
 *
 * @property upstreamName 对应的官方枚举常量名。
 */
enum class QoderInlayTriggerEvent(val upstreamName: String) {
  Typing("TYPING"),
  ManualTrigger("MANUAL_TRIGGER"),
}

/**
 * 官方 `CompletionTriggerModeEnum` 枚举的强类型镜像。
 *
 * @property upstreamName 对应的官方枚举常量名。
 */
enum class QoderCompletionTriggerMode(val upstreamName: String) {
  Auto("AUTO"),
  Manual("MANUAL"),
}
