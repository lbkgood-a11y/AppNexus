/**
 * 国际化语言判断与后端双语字段取值工具。
 * 仅用于从服务端已返回的双语数据字段（如 nameZh / nameEn、titleZh / titleEn）中选取当前语言展示值；
 * 前端界面固定文案必须统一维护在 zh-CN.yaml 与 en.yaml 并通过 useI18n() 的 t(...) 读取。
 */

/**
 * 判断语言标识是否属于中文环境（如 zh、zh-CN、zh-TW）。
 *
 * @param locale 应用当前语言标识。
 * @return 若以 zh 开头（忽略大小写）返回 true，否则返回 false。
 */
export function isZhLocale(locale?: string | null): boolean {
  return Boolean(locale && locale.toLowerCase().startsWith("zh"));
}

/**
 * 按当前应用语言从双语数据字段中选取展示文案；目标语言为空时自动回退另一语言，均为空则返回 fallback。
 *
 * @param locale 应用当前语言标识。
 * @param zh 中文文案（如服务端 DTO 的 nameZh / titleZh）。
 * @param en 英文文案（如服务端 DTO 的 nameEn / titleEn）。
 * @param fallback 双语值均为空时的兜底文案，默认空字符串。
 * @return 选取后的展示文案。
 */
export function localizedText(
  locale: string | null | undefined,
  zh?: string | null,
  en?: string | null,
  fallback = ""
): string {
  if (isZhLocale(locale)) return zh || en || fallback;
  return en || zh || fallback;
}
