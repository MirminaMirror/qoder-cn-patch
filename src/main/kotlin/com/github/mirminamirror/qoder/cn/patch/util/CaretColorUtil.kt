package com.github.mirminamirror.qoder.cn.patch.util

import com.intellij.ui.ColorUtil
import com.intellij.ui.JBColor
import java.awt.Color

/** 默认光标高亮颜色的 RGB 整数值。 */
const val DEFAULT_CARET_COLOR_RGB: Int = 0xFF79C6

/** 默认光标高亮颜色的 `#RRGGBB` 字符串表示。 */
const val DEFAULT_CARET_COLOR_HEX: String = "#FF79C6"

/** 默认光标高亮 [Color] 实例。 */
val defaultCaretColor: Color = JBColor(DEFAULT_CARET_COLOR_RGB, DEFAULT_CARET_COLOR_RGB)

private val strictHexPattern = Regex("^#?[0-9a-fA-F]{6}$")

/**
 * 将十六进制颜色字符串解析为 [Color]。
 *
 * 支持带或不带 `#` 前缀的 6 位色值；为空或格式非法时安全回退为 [defaultCaretColor]。
 */
fun String?.parseCaretColor(): Color =
  parseValidCaretColorOrNull() ?: defaultCaretColor

/**
 * 将 [Color] 格式化为大写 `#RRGGBB` 十六进制字符串；为 null 时回退为 [DEFAULT_CARET_COLOR_HEX]。
 */
fun Color?.toCaretColorHex(): String {
  if (this == null) return DEFAULT_CARET_COLOR_HEX
  val html = ColorUtil.toHtmlColor(this).uppercase()
  return if (html.startsWith("#")) html else "#$html"
}

/**
 * 校验并归一化十六进制颜色字符串；无效值自动回退为 [DEFAULT_CARET_COLOR_HEX]。
 */
fun String?.normalizeCaretColorHex(): String =
  parseValidCaretColorOrNull().toCaretColorHex()

private fun String?.parseValidCaretColorOrNull(): Color? {
  val trimmed = this?.trim() ?: return null
  if (!strictHexPattern.matches(trimmed)) return null
  return ColorUtil.fromHex(trimmed, null)
}
