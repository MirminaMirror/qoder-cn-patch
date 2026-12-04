package com.github.mirminamirror.qoder.cn.patch.compat

/**
 * 官方 Qoder 配置读写与协议枚举查询网关。
 */
interface QoderSettingsGateway {
  
  /**
   * 打开一个绑定当前持久化 `CosySetting` 的读写会话；官方持久化服务未挂载时返回新建的兜底实例。
   *
   * @return 可供设置表单绑定读写的 [QoderCosySettingSession]。
   */
  fun openSettingSession(): QoderCosySettingSession
  
  /**
   * 解析指定补全长度等级在当前运行版本中的协议标签字符串。
   *
   * @param level 目标补全长度等级。
   * @return 官方枚举声明的协议标签；缺失时回退为 [QoderCompletionLengthLevel.defaultLabel]。
   */
  fun resolveCompletionLengthLabel(level: QoderCompletionLengthLevel): String
}

/**
 * 面向官方 `CosySetting` 的可读写配置会话契约。
 *
 * 各属性改动先写入内存会话对象，仅在调用 [applyToBackend] 后同步推送到官方语言服务后端。
 */
interface QoderCosySettingSession {
  
  /** 是否开启云端行内代码补全总开关。 */
  var isCloudEnabled: Boolean
  
  /** 是否开启自动触发；官方未显式配置时可能为 null。 */
  var isAutoTriggerEnabled: Boolean?
  
  /** 自动触发补全生成长度协议键值；未配置时为 null。 */
  var autoTriggerGenerateLength: String?
  
  /** 手动触发补全生成长度协议键值；未配置时为 null。 */
  var manualTriggerGenerateLength: String?
  
  /** IDE 原生补全弹窗展示时是否允许同时显示行内补全。 */
  var isShowInlineWhenIdeCompletion: Boolean
  
  /** 禁用自动触发补全的语言标识列表。 */
  var disableLanguages: List<String>
  
  /**
   * 将当前会话中的参数变更推送至官方语言服务后端。
   */
  fun applyToBackend()
}

/**
 * 基于反射内核的 [QoderSettingsGateway] 生产实现。
 *
 * @param reflectionKernel 上游反射内核。
 */
class QoderReflectionSettingsGateway(
  private val reflectionKernel: QoderReflectionKernel,
) : QoderSettingsGateway {
  
  override fun openSettingSession(): QoderCosySettingSession {
    val liveSetting = resolveLiveSetting()
    val settingObject = liveSetting ?: reflectionKernel.instantiate("common.CosySetting")
    return ReflectionCosySettingSession(reflectionKernel, settingObject)
  }
  
  override fun resolveCompletionLengthLabel(level: QoderCompletionLengthLevel): String {
    val enumEntry = reflectionKernel.resolveEnumConstant(
      "search.enums.CompletionGenerateLengthLevelEnum",
      level.upstreamName,
    ) ?: return level.defaultLabel
    val label = reflectionKernel.resolveTypedInstanceMethod(
      target = enumEntry.constant,
      methodName = "getLabel",
      parameterTypes = emptyArray(),
      expectedReturnType = String::class.java,
    )?.invoke()
    return label ?: level.defaultLabel
  }
  
  private fun resolveLiveSetting(): Any? {
    val persistent = reflectionKernel.resolveApplicationService("ui.config.CosyPersistentSetting", "persistentSetting")
                     ?: return null
    val state = reflectionKernel.resolveInstanceMethod(persistent, "getState", emptyArray())?.invoke()
    if (state != null) return state
    
    // 官方持久化组件刚挂载且状态为空时触发一次默认初始化，保证表单修改能随官方 XML 落盘
    reflectionKernel.resolveInstanceMethod(persistent, "noStateLoaded", emptyArray())?.invoke()
    return reflectionKernel.resolveInstanceMethod(persistent, "getState", emptyArray())?.invoke()
  }
}

/**
 * 通过反射操作底层 `CosySetting` 对象树的 [QoderCosySettingSession] 实现。
 *
 * @param reflectionKernel 上游反射内核。
 * @param setting 底层 `CosySetting` 实例；为 null 时所有读取退化为安全默认值、写入静默忽略。
 */
private class ReflectionCosySettingSession(
  private val reflectionKernel: QoderReflectionKernel,
  private val setting: Any?,
) : QoderCosySettingSession {
  
  private val parameterConfig: Any? by lazy(LazyThreadSafetyMode.PUBLICATION) {
    reflectionKernel.resolveInstanceMethod(setting, "getParameter", emptyArray())?.invoke()
  }
  
  private val cloudConfig: Any? by lazy(LazyThreadSafetyMode.PUBLICATION) {
    reflectionKernel.resolveInstanceMethod(parameterConfig, "getCloud", emptyArray())?.invoke()
  }
  
  private val autoTriggerConfig: Any? by lazy(LazyThreadSafetyMode.PUBLICATION) {
    reflectionKernel.resolveInstanceMethod(cloudConfig, "getAutoTrigger", emptyArray())?.invoke()
  }
  
  private val manualTriggerConfig: Any? by lazy(LazyThreadSafetyMode.PUBLICATION) {
    reflectionKernel.resolveInstanceMethod(cloudConfig, "getManualTrigger", emptyArray())?.invoke()
  }
  
  override var isCloudEnabled: Boolean
    get() = cloudConfig.readFlag("getEnable")
    set(value) = cloudConfig.writeProperty("setEnable", boxedBooleanType, value)
  
  override var isAutoTriggerEnabled: Boolean?
    get() = autoTriggerConfig.readNullableFlag("getEnable")
    set(value) = autoTriggerConfig.writeProperty("setEnable", boxedBooleanType, value)
  
  override var autoTriggerGenerateLength: String?
    get() = autoTriggerConfig.readString("getGenerateLength")
    set(value) = autoTriggerConfig.writeProperty("setGenerateLength", String::class.java, value)
  
  override var manualTriggerGenerateLength: String?
    get() = manualTriggerConfig.readString("getGenerateLength")
    set(value) = manualTriggerConfig.writeProperty("setGenerateLength", String::class.java, value)
  
  override var isShowInlineWhenIdeCompletion: Boolean
    get() = cloudConfig.readFlag("isShowInlineWhenIDECompletion")
    set(value) = cloudConfig.writeProperty("setShowInlineWhenIDECompletion", Boolean::class.java, value)
  
  override var disableLanguages: List<String>
    get() {
      val raw = reflectionKernel.resolveTypedInstanceMethod(
        target = cloudConfig,
        methodName = "getDisableLanguages",
        parameterTypes = emptyArray(),
        expectedReturnType = List::class.java,
      )?.invoke() ?: return emptyList()
      return raw.filterIsInstance<String>()
    }
    set(value) =
      cloudConfig.writeProperty("setDisableLanguages", List::class.java, value)
  
  override fun applyToBackend() {
    val parameter = parameterConfig ?: return
    val cosyInstance = reflectionKernel.resolveStaticFieldValue("core.Cosy", "INSTANCE") ?: return
    val paramsClass = reflectionKernel.resolveClass("core.lsp.model.params.ChangeUserSettingParams") ?: return
    reflectionKernel.resolveTypedInstanceMethod(
      target = cosyInstance,
      methodName = "updateConfig",
      parameterTypes = arrayOf(paramsClass),
      expectedReturnType = Void.TYPE,
    )?.invoke(parameter)
  }
  
  private fun Any?.readFlag(getterName: String): Boolean =
    readNullableFlag(getterName) == true
  
  private fun Any?.readNullableFlag(getterName: String): Boolean? =
    reflectionKernel.resolveTypedInstanceMethod(
      target = this@readNullableFlag,
      methodName = getterName,
      parameterTypes = emptyArray(),
      expectedReturnType = boxedBooleanType,
    )?.invoke()
  
  private fun Any?.readString(getterName: String): String? =
    reflectionKernel.resolveTypedInstanceMethod(
      target = this@readString,
      methodName = getterName,
      parameterTypes = emptyArray(),
      expectedReturnType = String::class.java,
    )?.invoke()
  
  private fun Any?.writeProperty(
    setterName: String,
    parameterType: Class<*>,
    value: Any?,
  ) {
    reflectionKernel.resolveTypedInstanceMethod(
      target = this@writeProperty,
      methodName = setterName,
      parameterTypes = arrayOf(parameterType),
      expectedReturnType = Void.TYPE,
    )?.invoke(value)
  }
  
  private companion object {
    val boxedBooleanType: Class<Boolean> = Boolean::class.javaObjectType
  }
}

/**
 * 官方 `CompletionGenerateLengthLevelEnum` 枚举的强类型镜像。
 *
 * @property upstreamName 对应的官方枚举常量名。
 * @property defaultLabel 上游枚举未就绪时使用的协议回退标签。
 */
enum class QoderCompletionLengthLevel(
  val upstreamName: String,
  val defaultLabel: String,
) {
  No("NO", "no"),
  LineLevel("LINE_LEVEL", "line"),
  Level1("LEVEL_1", "level_1"),
  Level2("LEVEL_2", "level_2"),
  Level3("LEVEL_3", "level_3"),
  ;
  
  companion object {
    
    /**
     * 根据持久化或传输使用的标签字符串解析对应的 [QoderCompletionLengthLevel] 枚举。
     *
     * @param label 长度标签字符串（如 `"level_3"`、`"line"`）。
     * @return 匹配到的枚举项；为空或未识别时返回 null。
     */
    fun fromLabel(label: String?): QoderCompletionLengthLevel? {
      val normalized = label?.trim()?.lowercase() ?: return null
      return entries.firstOrNull { it.defaultLabel == normalized }
    }
  }
}
