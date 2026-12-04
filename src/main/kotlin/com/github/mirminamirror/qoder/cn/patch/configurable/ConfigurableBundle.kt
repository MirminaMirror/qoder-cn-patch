package com.github.mirminamirror.qoder.cn.patch.configurable

import com.intellij.DynamicBundle
import org.jetbrains.annotations.NonNls
import org.jetbrains.annotations.PropertyKey

/**
 * 补丁插件国际化资源束访问入口。
 */
object ConfigurableBundle {
  
  private val bundle = DynamicBundle(ConfigurableBundle::class.java, CONFIGURABLE_BUNDLE_NAME)
  
  /**
   * 解析指定资源键对应的本地化消息。
   *
   * @param key 位于 `messages.ConfigurableBundle` 中的消息键名。
   * @param params 消息占位符格式化参数。
   * @return 对应当前 IDE 区域设置的本地化文案。
   */
  fun message(
    @PropertyKey(resourceBundle = CONFIGURABLE_BUNDLE_NAME) key: String,
    vararg params: Any,
  ): String = bundle.getMessage(key, *params)
}

/** 补丁插件国际化资源束基础路径。 */
@NonNls
const val CONFIGURABLE_BUNDLE_NAME: String = "messages.ConfigurableBundle"
