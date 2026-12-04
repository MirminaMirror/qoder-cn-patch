package com.github.mirminamirror.qoder.cn.patch.testutil

import com.intellij.openapi.progress.ProcessCanceledException
import org.jetbrains.org.objectweb.asm.ClassWriter
import org.jetbrains.org.objectweb.asm.Label
import org.jetbrains.org.objectweb.asm.MethodVisitor
import org.jetbrains.org.objectweb.asm.Opcodes

/**
 * 面向 Qoder 多版本字节码仿真的测试隔离 ClassLoader 工厂。
 *
 * 每个仿真环境均使用独立的 [ClassLoader] 与内嵌调用记录类，避免测试间共享静态状态。
 */
object QoderBytecodeStubFactory {
  
  /**
   * 构造指定版本与服务拓扑的隔离仿真环境。
   *
   * @param parentLoader 宿主平台类型与 JDK 类的父加载器。
   * @param spec 仿真环境配置规格。
   * @return 独立隔离的 [SimulatedQoderEnvironment]。
   */
  fun createEnvironment(
    parentLoader: ClassLoader,
    spec: StubEnvironmentSpec,
  ): SimulatedQoderEnvironment {
    val definitions = buildStubBytecodeMap(
      basePackage = spec.basePackage,
      includeApplicationServices = spec.hasApplicationServices,
      includeProductRuntime = spec.hasProductRuntime,
      includeChatButtonMethod = spec.hasChatButtonMethod,
      throwOnGenerate = spec.shouldThrowOnGenerate,
    )
    val namespacePrefix = "${spec.basePackage}."
    val stubLoader = object : ClassLoader(parentLoader) {
      override fun loadClass(name: String, resolve: Boolean): Class<*> {
        // 对仿真目标命名空间内的类强制封闭查找，防止穿透到测试 classpath 上的 2026.814 真实 JAR
        if (name.startsWith(namespacePrefix)) {
          synchronized(getClassLoadingLock(name)) {
            val loaded = findLoadedClass(name) ?: findClass(name)
            if (resolve) resolveClass(loaded)
            return loaded
          }
        }
        return super.loadClass(name, resolve)
      }
      
      override fun findClass(name: String): Class<*> {
        val bytes = definitions[name] ?: throw ClassNotFoundException(name)
        return defineClass(name, bytes, 0, bytes.size)
      }
    }
    return SimulatedQoderEnvironment(stubLoader, spec.basePackage)
  }
  
  private fun buildStubBytecodeMap(
    basePackage: String,
    includeApplicationServices: Boolean,
    includeProductRuntime: Boolean,
    includeChatButtonMethod: Boolean,
    throwOnGenerate: Boolean,
  ): Map<String, ByteArray> {
    val pkg = basePackage.replace('.', '/')
    val logInternal = "$pkg/test/StubCallLog"
    val result = linkedMapOf<String, ByteArray>()
    
    result["$basePackage.test.StubCallLog"] = emitCallLogClass(logInternal)
    result["$basePackage.search.enums.CompletionGenerateLengthLevelEnum"] = emitEnum(
      internalName = "$pkg/search/enums/CompletionGenerateLengthLevelEnum",
      entries = listOf(
        EnumEntrySpec.labeled("NO", "no"),
        EnumEntrySpec.labeled("LINE_LEVEL", "line"),
        EnumEntrySpec.labeled("LEVEL_1", "level_1"),
        EnumEntrySpec.labeled("LEVEL_2", "level_2"),
        EnumEntrySpec.labeled("LEVEL_3", "level_3"),
      ),
      withLabel = true,
    )
    result["$basePackage.search.enums.CompletionTriggerModeEnum"] = emitEnum(
      internalName = "$pkg/search/enums/CompletionTriggerModeEnum",
      entries = listOf(
        EnumEntrySpec.simple("AUTO"),
        EnumEntrySpec.simple("MANUAL"),
        EnumEntrySpec.simple("ACCEPT"),
        EnumEntrySpec.simple("TOGGLE"),
      ),
      withLabel = false,
    )
    result["$basePackage.editor.model.InlayDisposeEventEnum"] = emitEnum(
      internalName = "$pkg/editor/model/InlayDisposeEventEnum",
      entries = listOf(
        EnumEntrySpec.simple("TYPING"),
        EnumEntrySpec.simple("CHANGE_CARET"),
        EnumEntrySpec.simple("TRIGGER_ACTION"),
      ),
      withLabel = false,
    )
    result["$basePackage.editor.model.InlayTriggerEventEnum"] = emitEnum(
      internalName = "$pkg/editor/model/InlayTriggerEventEnum",
      entries = listOf(
        EnumEntrySpec.simple("TYPING"),
        EnumEntrySpec.simple("MANUAL_TRIGGER"),
      ),
      withLabel = false,
    )
    result["$basePackage.search.enums.InlineTriggerModeEnum"] = emitEnum(
      internalName = "$pkg/search/enums/InlineTriggerModeEnum",
      entries = listOf(
        EnumEntrySpec.simple("TYPING"),
        EnumEntrySpec.simple("AUTO"),
      ),
      withLabel = false,
    )
    result["$basePackage.editor.model.CompletionTriggerConfig"] = emitCompletionTriggerConfig(pkg)
    result[$$"$${basePackage}.core.lsp.model.params.ChangeUserSettingParams$CloudModelAutoTrigger"] =
      emitBeanClass(
        internalName = $$"$${pkg}/core/lsp/model/params/ChangeUserSettingParams$CloudModelAutoTrigger",
        fields = listOf(
          BeanField.plain("enable", "Ljava/lang/Boolean;", "getEnable", "setEnable"),
          BeanField.plain("generateLength", "Ljava/lang/String;", "getGenerateLength", "setGenerateLength"),
        ),
      )
    result[$$"$${basePackage}.core.lsp.model.params.ChangeUserSettingParams$CloudModelManualTrigger"] =
      emitBeanClass(
        internalName = $$"$${pkg}/core/lsp/model/params/ChangeUserSettingParams$CloudModelManualTrigger",
        fields = listOf(
          BeanField.plain("generateLength", "Ljava/lang/String;", "getGenerateLength", "setGenerateLength"),
        ),
      )
    result[$$"$${basePackage}.core.lsp.model.params.ChangeUserSettingParams$CloudModelParam"] =
      emitBeanClass(
        internalName = $$"$${pkg}/core/lsp/model/params/ChangeUserSettingParams$CloudModelParam",
        fields = listOf(
          BeanField.plain("enable", "Ljava/lang/Boolean;", "getEnable", "setEnable"),
          BeanField.nestedBean(
            "autoTrigger",
            $$"L$${pkg}/core/lsp/model/params/ChangeUserSettingParams$CloudModelAutoTrigger;",
            "getAutoTrigger",
            "setAutoTrigger",
            initInstanceInternal = $$"$${pkg}/core/lsp/model/params/ChangeUserSettingParams$CloudModelAutoTrigger",
          ),
          BeanField.nestedBean(
            "manualTrigger",
            $$"L$${pkg}/core/lsp/model/params/ChangeUserSettingParams$CloudModelManualTrigger;",
            "getManualTrigger",
            "setManualTrigger",
            initInstanceInternal = $$"$${pkg}/core/lsp/model/params/ChangeUserSettingParams$CloudModelManualTrigger",
          ),
          BeanField.plain(
            "showInlineWhenIDECompletion",
            "Z",
            "isShowInlineWhenIDECompletion",
            "setShowInlineWhenIDECompletion",
          ),
          BeanField.plain("disableLanguages", "Ljava/util/List;", "getDisableLanguages", "setDisableLanguages"),
        ),
      )
    result["$basePackage.core.lsp.model.params.ChangeUserSettingParams"] = emitBeanClass(
      internalName = "$pkg/core/lsp/model/params/ChangeUserSettingParams",
      fields = listOf(
        BeanField.nestedBean(
          "cloud",
          $$"L$${pkg}/core/lsp/model/params/ChangeUserSettingParams$CloudModelParam;",
          "getCloud",
          "setCloud",
          initInstanceInternal = $$"$${pkg}/core/lsp/model/params/ChangeUserSettingParams$CloudModelParam",
        ),
      ),
    )
    result["$basePackage.common.CosySetting"] = emitBeanClass(
      internalName = "$pkg/common/CosySetting",
      fields = listOf(
        BeanField.nestedBean(
          "parameter",
          "L$pkg/core/lsp/model/params/ChangeUserSettingParams;",
          "getParameter",
          "setParameter",
          initInstanceInternal = "$pkg/core/lsp/model/params/ChangeUserSettingParams",
        ),
        BeanField.plain("showInlineTriggerTips", "Z", "isShowInlineTriggerTips", "setShowInlineTriggerTips"),
      ),
    )
    result["$basePackage.ui.config.CosyPersistentSetting"] = emitCosyPersistentSetting(pkg)
    result["$basePackage.completion.trigger.TriggerCheckContext"] = emitBeanClass(
      internalName = "$pkg/completion/trigger/TriggerCheckContext",
      fields = listOf(
        BeanField.plain("editor", "Lcom/intellij/openapi/editor/Editor;", "getEditor", "setEditor"),
        BeanField.plain("oldOffset", "I", "getOldOffset", "setOldOffset"),
        BeanField.plain("newOffset", "I", "getNewOffset", "setNewOffset"),
        BeanField.plain("caretElement", "Lcom/intellij/psi/PsiElement;", "getCaretElement", "setCaretElement"),
        BeanField.plain("commandName", "Ljava/lang/String;", "getCommandName", "setCommandName"),
      ),
    )
    result["$basePackage.completion.trigger.TriggerExecutor"] = emitTriggerExecutor(pkg, logInternal)
    result["$basePackage.completion.trigger.TriggerExecutorFactory"] = emitTriggerExecutorFactory(pkg)
    result["$basePackage.editor.CosyInlayRenderer"] = emitInterface("$pkg/editor/CosyInlayRenderer", emptyList())
    result["$basePackage.editor.CosyDefaultInlayRenderer"] = emitDefaultConstructorClass(
      "$pkg/editor/CosyDefaultInlayRenderer",
      listOf("$pkg/editor/CosyInlayRenderer"),
    )
    result["$basePackage.editor.CosyInlayManager"] = emitInterface(
      "$pkg/editor/CosyInlayManager",
      listOf(
        InterfaceMethodSpec("isAvailable", "(Lcom/intellij/openapi/editor/Editor;)Z"),
        InterfaceMethodSpec("hasCompletionInlays", "(Lcom/intellij/openapi/editor/Editor;)Z"),
      ),
    )
    result["$basePackage.editor.CosyInlayManagerStub"] = emitBooleanTrueImpl(
      "$pkg/editor/CosyInlayManagerStub",
      "$pkg/editor/CosyInlayManager",
      listOf(
        InterfaceMethodSpec("isAvailable", "(Lcom/intellij/openapi/editor/Editor;)Z"),
        InterfaceMethodSpec("hasCompletionInlays", "(Lcom/intellij/openapi/editor/Editor;)Z"),
      ),
    )
    result["$basePackage.editor.inline.InlineEditUtil"] = emitInlineEditUtil(pkg, logInternal)
    result["$basePackage.util.CompletionUtil"] = emitCompletionUtil(pkg, logInternal)
    result["$basePackage.editor.request.InlayPreviewRequest"] =
      emitInlayPreviewRequest(pkg, logInternal, throwOnGenerate)
    result["$basePackage.editor.request.NextCompletionRequest"] = emitNextCompletionRequest(pkg, logInternal)
    result["$basePackage.editor.request.NewNesRequestBuilder"] = emitNewNesRequestBuilder(pkg, logInternal)
    result["$basePackage.editor.InlayCompletionHintFactory"] =
      emitHintFactory(pkg, logInternal, includeChatButtonMethod)
    result["$basePackage.core.Cosy"] = emitCosySingleton(pkg, logInternal)
    
    if (includeApplicationServices) {
      result["$basePackage.service.ApplicationServices"] = emitApplicationServices(pkg)
    }
    if (includeProductRuntime) {
      result["$basePackage.product.ProductRuntime"] = emitProductRuntime(pkg)
    }
    return result
  }
  
  private fun emitCallLogClass(internalName: String): ByteArray {
    val cw = ClassWriter(ClassWriter.COMPUTE_MAXS)
    cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC or Opcodes.ACC_SUPER, internalName, null, "java/lang/Object", null)
    cw.visitField(
      Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC or Opcodes.ACC_FINAL,
      "CALLS",
      "Ljava/util/List;",
      null,
      null,
    ).visitEnd()
    emitNoArgSuperConstructor(cw)
    cw.visitMethod(Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC, "record", "(Ljava/lang/String;)V", null, null).apply {
      visitCode()
      visitFieldInsn(Opcodes.GETSTATIC, internalName, "CALLS", "Ljava/util/List;")
      visitVarInsn(Opcodes.ALOAD, 0)
      visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/util/List", "add", "(Ljava/lang/Object;)Z", true)
      visitInsn(Opcodes.POP)
      visitInsn(Opcodes.RETURN)
      visitMaxs(2, 1)
      visitEnd()
    }
    cw.visitMethod(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null).apply {
      visitCode()
      visitTypeInsn(Opcodes.NEW, "java/util/concurrent/CopyOnWriteArrayList")
      visitInsn(Opcodes.DUP)
      visitMethodInsn(Opcodes.INVOKESPECIAL, "java/util/concurrent/CopyOnWriteArrayList", "<init>", "()V", false)
      visitFieldInsn(Opcodes.PUTSTATIC, internalName, "CALLS", "Ljava/util/List;")
      visitInsn(Opcodes.RETURN)
      visitMaxs(2, 0)
      visitEnd()
    }
    cw.visitEnd()
    return cw.toByteArray()
  }
  
  private fun emitEnum(
    internalName: String,
    entries: List<EnumEntrySpec>,
    withLabel: Boolean,
  ): ByteArray {
    val cw = ClassWriter(ClassWriter.COMPUTE_MAXS)
    val desc = "L$internalName;"
    val arrayDesc = "[$desc"
    cw.visit(
      Opcodes.V17,
      Opcodes.ACC_PUBLIC or Opcodes.ACC_FINAL or Opcodes.ACC_SUPER or Opcodes.ACC_ENUM,
      internalName,
      "Ljava/lang/Enum<$desc>;",
      "java/lang/Enum",
      null,
    )
    for (entry in entries) {
      cw.visitField(
        Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC or Opcodes.ACC_FINAL or Opcodes.ACC_ENUM,
        entry.name,
        desc,
        null,
        null,
      ).visitEnd()
    }
    if (withLabel) {
      cw.visitField(Opcodes.ACC_PRIVATE or Opcodes.ACC_FINAL, "label", "Ljava/lang/String;", null, null).visitEnd()
    }
    cw.visitField(
      Opcodes.ACC_PRIVATE or Opcodes.ACC_STATIC or Opcodes.ACC_FINAL or Opcodes.ACC_SYNTHETIC,
      $$"$VALUES",
      arrayDesc,
      null,
      null,
    ).visitEnd()
    
    val ctorDesc = if (withLabel) "(Ljava/lang/String;ILjava/lang/String;)V" else "(Ljava/lang/String;I)V"
    cw.visitMethod(Opcodes.ACC_PRIVATE, "<init>", ctorDesc, null, null).apply {
      visitCode()
      visitVarInsn(Opcodes.ALOAD, 0)
      visitVarInsn(Opcodes.ALOAD, 1)
      visitVarInsn(Opcodes.ILOAD, 2)
      visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Enum", "<init>", "(Ljava/lang/String;I)V", false)
      if (withLabel) {
        visitVarInsn(Opcodes.ALOAD, 0)
        visitVarInsn(Opcodes.ALOAD, 3)
        visitFieldInsn(Opcodes.PUTFIELD, internalName, "label", "Ljava/lang/String;")
      }
      visitInsn(Opcodes.RETURN)
      visitMaxs(4, 4)
      visitEnd()
    }
    
    if (withLabel) {
      cw.visitMethod(Opcodes.ACC_PUBLIC, "getLabel", "()Ljava/lang/String;", null, null).apply {
        visitCode()
        visitVarInsn(Opcodes.ALOAD, 0)
        visitFieldInsn(Opcodes.GETFIELD, internalName, "label", "Ljava/lang/String;")
        visitInsn(Opcodes.ARETURN)
        visitMaxs(1, 1)
        visitEnd()
      }
    }
    
    cw.visitMethod(Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC, "values", "()$arrayDesc", null, null).apply {
      visitCode()
      visitFieldInsn(Opcodes.GETSTATIC, internalName, $$"$VALUES", arrayDesc)
      visitMethodInsn(Opcodes.INVOKEVIRTUAL, arrayDesc, "clone", "()Ljava/lang/Object;", false)
      visitTypeInsn(Opcodes.CHECKCAST, arrayDesc)
      visitInsn(Opcodes.ARETURN)
      visitMaxs(1, 0)
      visitEnd()
    }
    
    cw.visitMethod(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null).apply {
      visitCode()
      for (index in entries.indices) {
        val entry = entries[index]
        visitTypeInsn(Opcodes.NEW, internalName)
        visitInsn(Opcodes.DUP)
        visitLdcInsn(entry.name)
        visitIntInsn(Opcodes.BIPUSH, index)
        if (withLabel) visitLdcInsn(entry.label)
        visitMethodInsn(Opcodes.INVOKESPECIAL, internalName, "<init>", ctorDesc, false)
        visitFieldInsn(Opcodes.PUTSTATIC, internalName, entry.name, desc)
      }
      visitIntInsn(Opcodes.BIPUSH, entries.size)
      visitTypeInsn(Opcodes.ANEWARRAY, internalName)
      for (index in entries.indices) {
        val entry = entries[index]
        visitInsn(Opcodes.DUP)
        visitIntInsn(Opcodes.BIPUSH, index)
        visitFieldInsn(Opcodes.GETSTATIC, internalName, entry.name, desc)
        visitInsn(Opcodes.AASTORE)
      }
      visitFieldInsn(Opcodes.PUTSTATIC, internalName, $$"$VALUES", arrayDesc)
      visitInsn(Opcodes.RETURN)
      visitMaxs(5, 0)
      visitEnd()
    }
    
    cw.visitEnd()
    return cw.toByteArray()
  }
  
  private fun emitInterface(internalName: String, methods: List<InterfaceMethodSpec>): ByteArray {
    val cw = ClassWriter(0)
    cw.visit(
      Opcodes.V17,
      Opcodes.ACC_PUBLIC or Opcodes.ACC_INTERFACE or Opcodes.ACC_ABSTRACT,
      internalName,
      null,
      "java/lang/Object",
      null,
    )
    for (method in methods) {
      cw.visitMethod(Opcodes.ACC_PUBLIC or Opcodes.ACC_ABSTRACT, method.name, method.descriptor, null, null).visitEnd()
    }
    cw.visitEnd()
    return cw.toByteArray()
  }
  
  private fun emitDefaultConstructorClass(internalName: String, interfaces: List<String>): ByteArray {
    val cw = ClassWriter(ClassWriter.COMPUTE_MAXS)
    cw.visit(
      Opcodes.V17,
      Opcodes.ACC_PUBLIC or Opcodes.ACC_SUPER,
      internalName,
      null,
      "java/lang/Object",
      interfaces.toTypedArray(),
    )
    emitNoArgSuperConstructor(cw)
    cw.visitEnd()
    return cw.toByteArray()
  }
  
  private fun emitBooleanTrueImpl(
    internalName: String,
    interfaceInternal: String,
    methods: List<InterfaceMethodSpec>,
  ): ByteArray {
    val cw = ClassWriter(ClassWriter.COMPUTE_MAXS)
    cw.visit(
      Opcodes.V17,
      Opcodes.ACC_PUBLIC or Opcodes.ACC_SUPER,
      internalName,
      null,
      "java/lang/Object",
      arrayOf(interfaceInternal),
    )
    emitNoArgSuperConstructor(cw)
    for (method in methods) {
      cw.visitMethod(Opcodes.ACC_PUBLIC, method.name, method.descriptor, null, null).apply {
        visitCode()
        visitInsn(Opcodes.ICONST_1)
        visitInsn(Opcodes.IRETURN)
        visitMaxs(1, 2)
        visitEnd()
      }
    }
    cw.visitEnd()
    return cw.toByteArray()
  }
  
  private fun emitCompletionTriggerConfig(pkg: String): ByteArray {
    val internalName = "$pkg/editor/model/CompletionTriggerConfig"
    val levelDesc = "L$pkg/search/enums/CompletionGenerateLengthLevelEnum;"
    val eventDesc = "L$pkg/editor/model/InlayTriggerEventEnum;"
    val selfDesc = "L$internalName;"
    val cw = ClassWriter(ClassWriter.COMPUTE_MAXS)
    cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC or Opcodes.ACC_SUPER, internalName, null, "java/lang/Object", null)
    cw.visitField(Opcodes.ACC_PRIVATE, "forceGenerateLengthLevel", levelDesc, null, null).visitEnd()
    emitNoArgSuperConstructor(cw)
    cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "($levelDesc$eventDesc)V", null, null).apply {
      visitCode()
      visitVarInsn(Opcodes.ALOAD, 0)
      visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false)
      visitVarInsn(Opcodes.ALOAD, 0)
      visitVarInsn(Opcodes.ALOAD, 1)
      visitFieldInsn(Opcodes.PUTFIELD, internalName, "forceGenerateLengthLevel", levelDesc)
      visitInsn(Opcodes.RETURN)
      visitMaxs(2, 3)
      visitEnd()
    }
    cw.visitMethod(Opcodes.ACC_PUBLIC, "getForceGenerateLengthLevel", "()$levelDesc", null, null).apply {
      visitCode()
      visitVarInsn(Opcodes.ALOAD, 0)
      visitFieldInsn(Opcodes.GETFIELD, internalName, "forceGenerateLengthLevel", levelDesc)
      visitInsn(Opcodes.ARETURN)
      visitMaxs(1, 1)
      visitEnd()
    }
    cw.visitMethod(Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC, "defaultConfig", "($eventDesc)$selfDesc", null, null)
      .apply {
        visitCode()
        visitTypeInsn(Opcodes.NEW, internalName)
        visitInsn(Opcodes.DUP)
        visitInsn(Opcodes.ACONST_NULL)
        visitVarInsn(Opcodes.ALOAD, 0)
        visitMethodInsn(Opcodes.INVOKESPECIAL, internalName, "<init>", "($levelDesc$eventDesc)V", false)
        visitInsn(Opcodes.ARETURN)
        visitMaxs(4, 1)
        visitEnd()
      }
    cw.visitMethod(
      Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC,
      "customConfig",
      "($levelDesc$eventDesc)$selfDesc",
      null,
      null,
    ).apply {
      visitCode()
      visitTypeInsn(Opcodes.NEW, internalName)
      visitInsn(Opcodes.DUP)
      visitVarInsn(Opcodes.ALOAD, 0)
      visitVarInsn(Opcodes.ALOAD, 1)
      visitMethodInsn(Opcodes.INVOKESPECIAL, internalName, "<init>", "($levelDesc$eventDesc)V", false)
      visitInsn(Opcodes.ARETURN)
      visitMaxs(4, 2)
      visitEnd()
    }
    cw.visitEnd()
    return cw.toByteArray()
  }
  
  private fun emitBeanClass(internalName: String, fields: List<BeanField>): ByteArray {
    val cw = ClassWriter(ClassWriter.COMPUTE_MAXS)
    cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC or Opcodes.ACC_SUPER, internalName, null, "java/lang/Object", null)
    for (field in fields) {
      cw.visitField(Opcodes.ACC_PRIVATE, field.name, field.descriptor, null, null).visitEnd()
    }
    
    cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null).apply {
      visitCode()
      visitVarInsn(Opcodes.ALOAD, 0)
      visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false)
      for (field in fields) {
        if (field.initInstanceInternal != null) {
          visitVarInsn(Opcodes.ALOAD, 0)
          visitTypeInsn(Opcodes.NEW, field.initInstanceInternal)
          visitInsn(Opcodes.DUP)
          visitMethodInsn(Opcodes.INVOKESPECIAL, field.initInstanceInternal, "<init>", "()V", false)
          visitFieldInsn(Opcodes.PUTFIELD, internalName, field.name, field.descriptor)
        }
      }
      visitInsn(Opcodes.RETURN)
      visitMaxs(3, 1)
      visitEnd()
    }
    
    for (field in fields) {
      val isIntSlotPrimitive = field.descriptor == "Z" || field.descriptor == "I"
      cw.visitMethod(Opcodes.ACC_PUBLIC, field.getterName, "()${field.descriptor}", null, null).apply {
        visitCode()
        visitVarInsn(Opcodes.ALOAD, 0)
        visitFieldInsn(Opcodes.GETFIELD, internalName, field.name, field.descriptor)
        visitInsn(if (isIntSlotPrimitive) Opcodes.IRETURN else Opcodes.ARETURN)
        visitMaxs(1, 1)
        visitEnd()
      }
      cw.visitMethod(Opcodes.ACC_PUBLIC, field.setterName, "(${field.descriptor})V", null, null).apply {
        visitCode()
        visitVarInsn(Opcodes.ALOAD, 0)
        visitVarInsn(if (isIntSlotPrimitive) Opcodes.ILOAD else Opcodes.ALOAD, 1)
        visitFieldInsn(Opcodes.PUTFIELD, internalName, field.name, field.descriptor)
        visitInsn(Opcodes.RETURN)
        visitMaxs(2, 2)
        visitEnd()
      }
    }
    
    cw.visitEnd()
    return cw.toByteArray()
  }
  
  private fun emitInlineEditUtil(pkg: String, logInternal: String): ByteArray {
    val cw = ClassWriter(ClassWriter.COMPUTE_MAXS)
    val internal = "$pkg/editor/inline/InlineEditUtil"
    cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC or Opcodes.ACC_SUPER, internal, null, "java/lang/Object", null)
    emitNoArgSuperConstructor(cw)
    cw.visitMethod(Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC, "isEnableNEXT", "()Z", null, null).apply {
      visitCode()
      visitInsn(Opcodes.ICONST_1)
      visitInsn(Opcodes.IRETURN)
      visitMaxs(1, 0)
      visitEnd()
    }
    cw.visitMethod(
      Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC,
      "disposeAllInline",
      "(Lcom/intellij/openapi/editor/Editor;L$pkg/editor/model/InlayDisposeEventEnum;)V",
      null,
      null,
    ).apply {
      visitCode()
      emitRecordCall(this, logInternal, "disposeAllInline:2")
      visitInsn(Opcodes.RETURN)
      visitMaxs(1, 2)
      visitEnd()
    }
    cw.visitMethod(
      Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC,
      "disposeAllInline",
      "(Lcom/intellij/openapi/editor/Editor;L$pkg/editor/model/InlayDisposeEventEnum;Ljava/lang/String;)V",
      null,
      null,
    ).apply {
      visitCode()
      emitRecordCall(this, logInternal, "disposeAllInline:3")
      visitInsn(Opcodes.RETURN)
      visitMaxs(1, 3)
      visitEnd()
    }
    cw.visitEnd()
    return cw.toByteArray()
  }
  
  private fun emitCompletionUtil(pkg: String, logInternal: String): ByteArray {
    val cw = ClassWriter(ClassWriter.COMPUTE_MAXS)
    val internal = "$pkg/util/CompletionUtil"
    cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC or Opcodes.ACC_SUPER, internal, null, "java/lang/Object", null)
    emitNoArgSuperConstructor(cw)
    cw.visitMethod(
      Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC,
      "isTriggerWhenLookup",
      "(Lcom/intellij/openapi/editor/Editor;)Z",
      null,
      null,
    ).apply {
      visitCode()
      visitInsn(Opcodes.ICONST_1)
      visitInsn(Opcodes.IRETURN)
      visitMaxs(1, 1)
      visitEnd()
    }
    cw.visitMethod(
      Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC,
      "triggerCursorPreCompletion",
      "(Lcom/intellij/openapi/editor/Editor;)V",
      null,
      null,
    ).apply {
      visitCode()
      emitRecordCall(this, logInternal, "triggerCursorPreCompletion")
      visitInsn(Opcodes.RETURN)
      visitMaxs(1, 1)
      visitEnd()
    }
    cw.visitEnd()
    return cw.toByteArray()
  }
  
  private fun emitInlayPreviewRequest(
    pkg: String,
    logInternal: String,
    throwOnGenerate: Boolean,
  ): ByteArray {
    val cw = ClassWriter(ClassWriter.COMPUTE_FRAMES or ClassWriter.COMPUTE_MAXS)
    val internal = "$pkg/editor/request/InlayPreviewRequest"
    val configInternal = "$pkg/editor/model/CompletionTriggerConfig"
    val levelInternal = "$pkg/search/enums/CompletionGenerateLengthLevelEnum"
    cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC or Opcodes.ACC_SUPER, internal, null, "java/lang/Object", null)
    emitNoArgSuperConstructor(cw)
    cw.visitMethod(Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC, "build", "()L$internal;", null, null).apply {
      visitCode()
      visitTypeInsn(Opcodes.NEW, internal)
      visitInsn(Opcodes.DUP)
      visitMethodInsn(Opcodes.INVOKESPECIAL, internal, "<init>", "()V", false)
      visitInsn(Opcodes.ARETURN)
      visitMaxs(2, 0)
      visitEnd()
    }
    val generateDesc = "(L$configInternal;" +
                       "Lcom/intellij/openapi/editor/Editor;" +
                       "L$pkg/search/enums/CompletionTriggerModeEnum;)V"
    cw.visitMethod(
      Opcodes.ACC_PUBLIC,
      "generate",
      generateDesc,
      null,
      null,
    ).apply {
      visitCode()
      if (throwOnGenerate) {
        visitTypeInsn(Opcodes.NEW, "com/intellij/openapi/progress/ProcessCanceledException")
        visitInsn(Opcodes.DUP)
        visitMethodInsn(
          Opcodes.INVOKESPECIAL,
          "com/intellij/openapi/progress/ProcessCanceledException",
          "<init>",
          "()V",
          false,
        )
        visitInsn(Opcodes.ATHROW)
      } else {
        emitRecordCall(this, logInternal, "generate")
        val doneLabel = Label()
        visitVarInsn(Opcodes.ALOAD, 1)
        visitMethodInsn(
          Opcodes.INVOKEVIRTUAL,
          configInternal,
          "getForceGenerateLengthLevel",
          "()L$levelInternal;",
          false,
        )
        visitVarInsn(Opcodes.ASTORE, 4)
        visitVarInsn(Opcodes.ALOAD, 4)
        visitJumpInsn(Opcodes.IFNULL, doneLabel)
        visitLdcInsn("generate:force:")
        visitVarInsn(Opcodes.ALOAD, 4)
        visitMethodInsn(
          Opcodes.INVOKEVIRTUAL,
          levelInternal,
          "getLabel",
          "()Ljava/lang/String;",
          false,
        )
        visitMethodInsn(
          Opcodes.INVOKEVIRTUAL,
          "java/lang/String",
          "concat",
          "(Ljava/lang/String;)Ljava/lang/String;",
          false,
        )
        visitMethodInsn(
          Opcodes.INVOKESTATIC,
          logInternal,
          "record",
          "(Ljava/lang/String;)V",
          false,
        )
        visitLabel(doneLabel)
        visitInsn(Opcodes.RETURN)
      }
      visitMaxs(3, 5)
      visitEnd()
    }
    cw.visitEnd()
    return cw.toByteArray()
  }
  
  private fun emitNextCompletionRequest(pkg: String, logInternal: String): ByteArray {
    val cw = ClassWriter(ClassWriter.COMPUTE_MAXS)
    val internal = "$pkg/editor/request/NextCompletionRequest"
    cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC or Opcodes.ACC_SUPER, internal, null, "java/lang/Object", null)
    emitNoArgSuperConstructor(cw)
    cw.visitMethod(Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC, "build", "()L$internal;", null, null).apply {
      visitCode()
      visitTypeInsn(Opcodes.NEW, internal)
      visitInsn(Opcodes.DUP)
      visitMethodInsn(Opcodes.INVOKESPECIAL, internal, "<init>", "()V", false)
      visitInsn(Opcodes.ARETURN)
      visitMaxs(2, 0)
      visitEnd()
    }
    cw.visitMethod(
      Opcodes.ACC_PUBLIC,
      "triggerNext",
      "(Lcom/intellij/openapi/editor/Editor;)V",
      null,
      null,
    ).apply {
      visitCode()
      emitRecordCall(this, logInternal, "triggerNext")
      visitInsn(Opcodes.RETURN)
      visitMaxs(1, 2)
      visitEnd()
    }
    cw.visitEnd()
    return cw.toByteArray()
  }
  
  private fun emitHintFactory(
    pkg: String,
    logInternal: String,
    includeChatButtonMethod: Boolean,
  ): ByteArray {
    val cw = ClassWriter(ClassWriter.COMPUTE_MAXS)
    val internal = "$pkg/editor/InlayCompletionHintFactory"
    cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC or Opcodes.ACC_SUPER, internal, null, "java/lang/Object", null)
    emitNoArgSuperConstructor(cw)
    cw.visitMethod(
      Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC,
      "showHintAtCaret",
      "(Lcom/intellij/openapi/editor/Editor;)V",
      null,
      null,
    ).apply {
      visitCode()
      emitRecordCall(this, logInternal, "showHintAtCaret")
      visitInsn(Opcodes.RETURN)
      visitMaxs(1, 1)
      visitEnd()
    }
    if (includeChatButtonMethod) {
      cw.visitMethod(
        Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC,
        "showChatButtonAtCaret",
        "(Lcom/intellij/openapi/editor/Editor;)V",
        null,
        null,
      ).apply {
        visitCode()
        emitRecordCall(this, logInternal, "showChatButtonAtCaret")
        visitInsn(Opcodes.RETURN)
        visitMaxs(1, 1)
        visitEnd()
      }
    }
    cw.visitEnd()
    return cw.toByteArray()
  }
  
  private fun emitCosyPersistentSetting(pkg: String): ByteArray {
    val cw = ClassWriter(ClassWriter.COMPUTE_FRAMES or ClassWriter.COMPUTE_MAXS)
    val internal = "$pkg/ui/config/CosyPersistentSetting"
    val stateInternal = "$pkg/common/CosySetting"
    val stateDesc = "L$stateInternal;"
    val paramsInternal = "$pkg/core/lsp/model/params/ChangeUserSettingParams"
    val cloudInternal = $$"$$pkg/core/lsp/model/params/ChangeUserSettingParams$CloudModelParam"
    val autoInternal = $$"$$pkg/core/lsp/model/params/ChangeUserSettingParams$CloudModelAutoTrigger"
    val modeDesc = "L$pkg/search/enums/CompletionTriggerModeEnum;"
    cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC or Opcodes.ACC_SUPER, internal, null, "java/lang/Object", null)
    cw.visitField(Opcodes.ACC_PRIVATE, "state", stateDesc, null, null).visitEnd()
    
    cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null).apply {
      visitCode()
      visitVarInsn(Opcodes.ALOAD, 0)
      visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false)
      visitVarInsn(Opcodes.ALOAD, 0)
      visitTypeInsn(Opcodes.NEW, stateInternal)
      visitInsn(Opcodes.DUP)
      visitMethodInsn(Opcodes.INVOKESPECIAL, stateInternal, "<init>", "()V", false)
      visitFieldInsn(Opcodes.PUTFIELD, internal, "state", stateDesc)
      visitInsn(Opcodes.RETURN)
      visitMaxs(3, 1)
      visitEnd()
    }
    cw.visitMethod(Opcodes.ACC_PUBLIC, "getState", "()$stateDesc", null, null).apply {
      visitCode()
      visitVarInsn(Opcodes.ALOAD, 0)
      visitFieldInsn(Opcodes.GETFIELD, internal, "state", stateDesc)
      visitInsn(Opcodes.ARETURN)
      visitMaxs(1, 1)
      visitEnd()
    }
    cw.visitMethod(Opcodes.ACC_PUBLIC, "setState", "($stateDesc)V", null, null).apply {
      visitCode()
      visitVarInsn(Opcodes.ALOAD, 0)
      visitVarInsn(Opcodes.ALOAD, 1)
      visitFieldInsn(Opcodes.PUTFIELD, internal, "state", stateDesc)
      visitInsn(Opcodes.RETURN)
      visitMaxs(2, 2)
      visitEnd()
    }
    cw.visitMethod(
      Opcodes.ACC_PUBLIC,
      "isEnableCloudCompletion",
      "($stateDesc$modeDesc)Z",
      null,
      null,
    ).apply {
      visitCode()
      val denyLabel = Label()
      visitVarInsn(Opcodes.ALOAD, 1)
      visitJumpInsn(Opcodes.IFNULL, denyLabel)
      visitVarInsn(Opcodes.ALOAD, 1)
      visitMethodInsn(Opcodes.INVOKEVIRTUAL, stateInternal, "getParameter", "()L$paramsInternal;", false)
      visitMethodInsn(Opcodes.INVOKEVIRTUAL, paramsInternal, "getCloud", "()L$cloudInternal;", false)
      visitInsn(Opcodes.DUP)
      visitVarInsn(Opcodes.ASTORE, 3)
      visitMethodInsn(Opcodes.INVOKEVIRTUAL, cloudInternal, "getEnable", "()Ljava/lang/Boolean;", false)
      visitFieldInsn(Opcodes.GETSTATIC, "java/lang/Boolean", "TRUE", "Ljava/lang/Boolean;")
      visitMethodInsn(
        Opcodes.INVOKESTATIC, "java/util/Objects", "equals", "(Ljava/lang/Object;Ljava/lang/Object;)Z", false,
      )
      visitJumpInsn(Opcodes.IFEQ, denyLabel)
      visitVarInsn(Opcodes.ALOAD, 3)
      visitMethodInsn(Opcodes.INVOKEVIRTUAL, cloudInternal, "getAutoTrigger", "()L$autoInternal;", false)
      visitMethodInsn(Opcodes.INVOKEVIRTUAL, autoInternal, "getEnable", "()Ljava/lang/Boolean;", false)
      visitFieldInsn(Opcodes.GETSTATIC, "java/lang/Boolean", "TRUE", "Ljava/lang/Boolean;")
      visitMethodInsn(
        Opcodes.INVOKESTATIC, "java/util/Objects", "equals", "(Ljava/lang/Object;Ljava/lang/Object;)Z", false,
      )
      visitJumpInsn(Opcodes.IFEQ, denyLabel)
      visitInsn(Opcodes.ICONST_1)
      visitInsn(Opcodes.IRETURN)
      visitLabel(denyLabel)
      visitInsn(Opcodes.ICONST_0)
      visitInsn(Opcodes.IRETURN)
      visitMaxs(3, 4)
      visitEnd()
    }
    cw.visitEnd()
    return cw.toByteArray()
  }
  
  private fun emitTriggerExecutor(pkg: String, logInternal: String): ByteArray {
    val cw = ClassWriter(ClassWriter.COMPUTE_FRAMES or ClassWriter.COMPUTE_MAXS)
    val internal = "$pkg/completion/trigger/TriggerExecutor"
    val contextInternal = "$pkg/completion/trigger/TriggerCheckContext"
    cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC or Opcodes.ACC_SUPER, internal, null, "java/lang/Object", null)
    emitNoArgSuperConstructor(cw)
    cw.visitMethod(Opcodes.ACC_PUBLIC, "check", "(L$contextInternal;Z)Z", null, null).apply {
      visitCode()
      emitRecordCall(this, logInternal, "triggerExecutor:check")
      visitLdcInsn("BLOCK_ME")
      visitVarInsn(Opcodes.ALOAD, 1)
      visitMethodInsn(Opcodes.INVOKEVIRTUAL, contextInternal, "getCommandName", "()Ljava/lang/String;", false)
      visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/String", "equals", "(Ljava/lang/Object;)Z", false)
      val allowLabel = Label()
      visitJumpInsn(Opcodes.IFEQ, allowLabel)
      visitInsn(Opcodes.ICONST_0)
      visitInsn(Opcodes.IRETURN)
      visitLabel(allowLabel)
      visitInsn(Opcodes.ICONST_1)
      visitInsn(Opcodes.IRETURN)
      visitMaxs(2, 3)
      visitEnd()
    }
    cw.visitEnd()
    return cw.toByteArray()
  }
  
  private fun emitTriggerExecutorFactory(pkg: String): ByteArray {
    val cw = ClassWriter(ClassWriter.COMPUTE_MAXS)
    val internal = "$pkg/completion/trigger/TriggerExecutorFactory"
    val executorInternal = "$pkg/completion/trigger/TriggerExecutor"
    val executorDesc = "L$executorInternal;"
    cw.visit(
      Opcodes.V17,
      Opcodes.ACC_PUBLIC or Opcodes.ACC_FINAL or Opcodes.ACC_SUPER,
      internal,
      null,
      "java/lang/Object",
      null,
    )
    cw.visitField(Opcodes.ACC_PRIVATE or Opcodes.ACC_STATIC or Opcodes.ACC_FINAL, "EXECUTOR", executorDesc, null, null)
      .visitEnd()
    emitNoArgSuperConstructor(cw)
    cw.visitMethod(Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC, "getCompletionExecutor", "()$executorDesc", null, null)
      .apply {
        visitCode()
        visitFieldInsn(Opcodes.GETSTATIC, internal, "EXECUTOR", executorDesc)
        visitInsn(Opcodes.ARETURN)
        visitMaxs(1, 0)
        visitEnd()
      }
    cw.visitMethod(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null).apply {
      visitCode()
      visitTypeInsn(Opcodes.NEW, executorInternal)
      visitInsn(Opcodes.DUP)
      visitMethodInsn(Opcodes.INVOKESPECIAL, executorInternal, "<init>", "()V", false)
      visitFieldInsn(Opcodes.PUTSTATIC, internal, "EXECUTOR", executorDesc)
      visitInsn(Opcodes.RETURN)
      visitMaxs(2, 0)
      visitEnd()
    }
    cw.visitEnd()
    return cw.toByteArray()
  }
  
  private fun emitNewNesRequestBuilder(pkg: String, logInternal: String): ByteArray {
    val cw = ClassWriter(ClassWriter.COMPUTE_MAXS)
    val internal = "$pkg/editor/request/NewNesRequestBuilder"
    val modeDesc = "L$pkg/search/enums/InlineTriggerModeEnum;"
    cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC or Opcodes.ACC_SUPER, internal, null, "java/lang/Object", null)
    emitNoArgSuperConstructor(cw)
    cw.visitMethod(Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC, "build", "()L$internal;", null, null).apply {
      visitCode()
      visitTypeInsn(Opcodes.NEW, internal)
      visitInsn(Opcodes.DUP)
      visitMethodInsn(Opcodes.INVOKESPECIAL, internal, "<init>", "()V", false)
      visitInsn(Opcodes.ARETURN)
      visitMaxs(2, 0)
      visitEnd()
    }
    cw.visitMethod(
      Opcodes.ACC_PUBLIC,
      "generate",
      "(Lcom/intellij/openapi/editor/Editor;I$modeDesc)V",
      null,
      null,
    ).apply {
      visitCode()
      emitRecordCall(this, logInternal, "nextEditGenerate")
      visitInsn(Opcodes.RETURN)
      visitMaxs(1, 4)
      visitEnd()
    }
    cw.visitEnd()
    return cw.toByteArray()
  }
  
  private fun emitCosySingleton(pkg: String, logInternal: String): ByteArray {
    val cw = ClassWriter(ClassWriter.COMPUTE_MAXS)
    val internal = "$pkg/core/Cosy"
    val desc = "L$internal;"
    cw.visit(
      Opcodes.V17,
      Opcodes.ACC_PUBLIC or Opcodes.ACC_FINAL or Opcodes.ACC_SUPER,
      internal,
      null,
      "java/lang/Object",
      null,
    )
    cw.visitField(Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC or Opcodes.ACC_FINAL, "INSTANCE", desc, null, null)
      .visitEnd()
    emitNoArgSuperConstructor(cw)
    cw.visitMethod(
      Opcodes.ACC_PUBLIC,
      "checkCosy",
      "(Lcom/intellij/openapi/project/Project;Z)Z",
      null,
      null,
    ).apply {
      visitCode()
      visitInsn(Opcodes.ICONST_1)
      visitInsn(Opcodes.IRETURN)
      visitMaxs(1, 3)
      visitEnd()
    }
    cw.visitMethod(
      Opcodes.ACC_PUBLIC,
      "updateConfig",
      "(L$pkg/core/lsp/model/params/ChangeUserSettingParams;)V",
      null,
      null,
    ).apply {
      visitCode()
      emitRecordCall(this, logInternal, "updateConfig")
      visitInsn(Opcodes.RETURN)
      visitMaxs(1, 2)
      visitEnd()
    }
    cw.visitMethod(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null).apply {
      visitCode()
      visitTypeInsn(Opcodes.NEW, internal)
      visitInsn(Opcodes.DUP)
      visitMethodInsn(Opcodes.INVOKESPECIAL, internal, "<init>", "()V", false)
      visitFieldInsn(Opcodes.PUTSTATIC, internal, "INSTANCE", desc)
      visitInsn(Opcodes.RETURN)
      visitMaxs(2, 0)
      visitEnd()
    }
    cw.visitEnd()
    return cw.toByteArray()
  }
  
  private fun emitApplicationServices(pkg: String): ByteArray {
    val cw = ClassWriter(ClassWriter.COMPUTE_MAXS)
    val internal = "$pkg/service/ApplicationServices"
    val inlayDesc = "L$pkg/editor/CosyInlayManager;"
    val settingDesc = "L$pkg/ui/config/CosyPersistentSetting;"
    cw.visit(
      Opcodes.V17,
      Opcodes.ACC_PUBLIC or Opcodes.ACC_FINAL or Opcodes.ACC_SUPER,
      internal,
      null,
      "java/lang/Object",
      null,
    )
    cw.visitField(Opcodes.ACC_PRIVATE or Opcodes.ACC_STATIC or Opcodes.ACC_FINAL, "INLAY", inlayDesc, null, null)
      .visitEnd()
    cw.visitField(Opcodes.ACC_PRIVATE or Opcodes.ACC_STATIC or Opcodes.ACC_FINAL, "SETTING", settingDesc, null, null)
      .visitEnd()
    emitNoArgSuperConstructor(cw)
    cw.visitMethod(Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC, "inlayManager", "()$inlayDesc", null, null).apply {
      visitCode()
      visitFieldInsn(Opcodes.GETSTATIC, internal, "INLAY", inlayDesc)
      visitInsn(Opcodes.ARETURN)
      visitMaxs(1, 0)
      visitEnd()
    }
    cw.visitMethod(Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC, "persistentSetting", "()$settingDesc", null, null).apply {
      visitCode()
      visitFieldInsn(Opcodes.GETSTATIC, internal, "SETTING", settingDesc)
      visitInsn(Opcodes.ARETURN)
      visitMaxs(1, 0)
      visitEnd()
    }
    cw.visitMethod(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null).apply {
      visitCode()
      visitTypeInsn(Opcodes.NEW, "$pkg/editor/CosyInlayManagerStub")
      visitInsn(Opcodes.DUP)
      visitMethodInsn(Opcodes.INVOKESPECIAL, "$pkg/editor/CosyInlayManagerStub", "<init>", "()V", false)
      visitFieldInsn(Opcodes.PUTSTATIC, internal, "INLAY", inlayDesc)
      visitTypeInsn(Opcodes.NEW, "$pkg/ui/config/CosyPersistentSetting")
      visitInsn(Opcodes.DUP)
      visitMethodInsn(Opcodes.INVOKESPECIAL, "$pkg/ui/config/CosyPersistentSetting", "<init>", "()V", false)
      visitFieldInsn(Opcodes.PUTSTATIC, internal, "SETTING", settingDesc)
      visitInsn(Opcodes.RETURN)
      visitMaxs(2, 0)
      visitEnd()
    }
    cw.visitEnd()
    return cw.toByteArray()
  }
  
  private fun emitProductRuntime(pkg: String): ByteArray {
    val cw = ClassWriter(ClassWriter.COMPUTE_FRAMES or ClassWriter.COMPUTE_MAXS)
    val internal = "$pkg/product/ProductRuntime"
    val inlayInterface = "$pkg/editor/CosyInlayManager"
    val inlayStub = "$pkg/editor/CosyInlayManagerStub"
    val settingClass = "$pkg/ui/config/CosyPersistentSetting"
    cw.visit(
      Opcodes.V17,
      Opcodes.ACC_PUBLIC or Opcodes.ACC_FINAL or Opcodes.ACC_SUPER,
      internal,
      null,
      "java/lang/Object",
      null,
    )
    emitNoArgSuperConstructor(cw)
    cw.visitMethod(
      Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC,
      "applicationServiceOrNull",
      "(Ljava/lang/Class;)Ljava/lang/Object;",
      null,
      null,
    ).apply {
      visitCode()
      visitVarInsn(Opcodes.ALOAD, 0)
      visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/Class", "getName", "()Ljava/lang/String;", false)
      visitVarInsn(Opcodes.ASTORE, 1)
      val trySettingLabel = Label()
      val nullLabel = Label()
      visitVarInsn(Opcodes.ALOAD, 1)
      visitLdcInsn(inlayInterface.replace('/', '.'))
      visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/String", "equals", "(Ljava/lang/Object;)Z", false)
      visitJumpInsn(Opcodes.IFEQ, trySettingLabel)
      visitTypeInsn(Opcodes.NEW, inlayStub)
      visitInsn(Opcodes.DUP)
      visitMethodInsn(Opcodes.INVOKESPECIAL, inlayStub, "<init>", "()V", false)
      visitInsn(Opcodes.ARETURN)
      visitLabel(trySettingLabel)
      visitVarInsn(Opcodes.ALOAD, 1)
      visitLdcInsn(settingClass.replace('/', '.'))
      visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/String", "equals", "(Ljava/lang/Object;)Z", false)
      visitJumpInsn(Opcodes.IFEQ, nullLabel)
      visitTypeInsn(Opcodes.NEW, settingClass)
      visitInsn(Opcodes.DUP)
      visitMethodInsn(Opcodes.INVOKESPECIAL, settingClass, "<init>", "()V", false)
      visitInsn(Opcodes.ARETURN)
      visitLabel(nullLabel)
      visitInsn(Opcodes.ACONST_NULL)
      visitInsn(Opcodes.ARETURN)
      visitMaxs(3, 2)
      visitEnd()
    }
    cw.visitEnd()
    return cw.toByteArray()
  }
  
  private fun emitNoArgSuperConstructor(cw: ClassWriter) {
    cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null).apply {
      visitCode()
      visitVarInsn(Opcodes.ALOAD, 0)
      visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false)
      visitInsn(Opcodes.RETURN)
      visitMaxs(1, 1)
      visitEnd()
    }
  }
  
  private fun emitRecordCall(mv: MethodVisitor, logInternal: String, tag: String) {
    mv.visitLdcInsn(tag)
    mv.visitMethodInsn(
      Opcodes.INVOKESTATIC,
      logInternal,
      "record",
      "(Ljava/lang/String;)V",
      false,
    )
  }
  
  private class BeanField(
    val name: String,
    val descriptor: String,
    val getterName: String,
    val setterName: String,
    val initInstanceInternal: String?,
  ) {
    companion object {
      fun plain(name: String, descriptor: String, getterName: String, setterName: String): BeanField =
        BeanField(name, descriptor, getterName, setterName, null)
      
      fun nestedBean(
        name: String,
        descriptor: String,
        getterName: String,
        setterName: String,
        initInstanceInternal: String,
      ): BeanField = BeanField(name, descriptor, getterName, setterName, initInstanceInternal)
    }
  }
  
  private class EnumEntrySpec(
    val name: String,
    val label: String?,
  ) {
    companion object {
      fun simple(name: String): EnumEntrySpec = EnumEntrySpec(name, null)
      fun labeled(name: String, label: String): EnumEntrySpec = EnumEntrySpec(name, label)
    }
  }
  
  private class InterfaceMethodSpec(
    val name: String,
    val descriptor: String,
  )
  
  /**
   * 代表一个独立的 Qoder 运行时 ClassLoader 沙盒环境。
   */
  class SimulatedQoderEnvironment(
    val classLoader: ClassLoader,
    private val basePackage: String,
  ) {
    
    /**
     * 获取当前隔离环境中记录到的全部上游桩方法调用标签。
     *
     * @return 按调用顺序记录的方法标签列表。
     */
    fun recordedCalls(): List<String> {
      val logClass = classLoader.loadClass("$basePackage.test.StubCallLog")
      val raw = logClass.getField("CALLS").get(null) as? List<*> ?: return emptyList()
      return raw.filterIsInstance<String>()
    }
    
    /**
     * 构造实现官方 `CosyInlayRenderer` 接口的测试实例。
     *
     * @return 新建的渲染器对象。
     */
    fun newInlayRenderer(): Any =
      classLoader.loadClass("$basePackage.editor.CosyDefaultInlayRenderer")
        .getDeclaredConstructor()
        .newInstance()
    
    /**
     * 加载指定相对类名的仿真官方类。
     *
     * @param relativeName 相对于 [basePackage] 的类名。
     * @return 加载得到的 [Class] 对象。
     */
    fun loadRelativeClass(relativeName: String): Class<*> =
      classLoader.loadClass("$basePackage.$relativeName")
    
    /**
     * 构造仿真 `CosyInlayManager` 实现类实例。
     *
     * @return 新建的服务实现对象。
     */
    fun newInlayManager(): Any =
      classLoader.loadClass("$basePackage.editor.CosyInlayManagerStub")
        .getDeclaredConstructor()
        .newInstance()
  }
}

/**
 * 构造仿真的 Qoder 运行时环境配置。
 *
 * @property basePackage 仿真的根包名（`com.qoder.intellij` 或 `com.alibabacloud.intellij.qoder`）。
 * @property hasApplicationServices 是否生成新版 `ApplicationServices` 静态门面类。
 * @property hasProductRuntime 是否生成 `ProductRuntime` 服务定位类。
 * @property hasChatButtonMethod 是否在 `InlayCompletionHintFactory` 中包含旧版 `showChatButtonAtCaret`。
 * @property shouldThrowOnGenerate 调用 `InlayPreviewRequest.generate` 时是否抛出 [ProcessCanceledException]。
 */
class StubEnvironmentSpec(
  val basePackage: String,
  val hasApplicationServices: Boolean,
  val hasProductRuntime: Boolean,
  val hasChatButtonMethod: Boolean,
  val shouldThrowOnGenerate: Boolean,
)
