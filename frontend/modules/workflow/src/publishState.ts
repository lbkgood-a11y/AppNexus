import type { WorkflowModel } from "./index";

/** 设计器页头可区分的草稿与发布状态，供状态标签和保存提示共享同一判定。 */
export type DesignerPublishStatusKind =
  | "unsaved"
  | "newDraft"
  | "unpublishedDraft"
  | "unpublishedChanges"
  | "published"
  | "saved";

/** 递归按属性名排序后序列化，避免后端 Jackson 与前端编辑对象键顺序不同造成误报未发布修改。 */
function normalizeValue(value: unknown): unknown {
  if (Array.isArray(value)) return value.map(normalizeValue);
  if (value && typeof value === "object") {
    return Object.fromEntries(
      Object.keys(value as Record<string, unknown>)
        .sort()
        .map((key) => [key, normalizeValue((value as Record<string, unknown>)[key])]),
    );
  }
  return value;
}

/**
 * 计算流程模型的规范化快照，用于对比当前草稿与最新已发布版本是否存在实质差异。
 * @param source 流程模型对象或后端返回的版本模型 JSON 字符串
 * @return 规范化后的 JSON 字符串；非法字符串返回 null
 */
export function canonicalWorkflowModel(source: WorkflowModel | string | null | undefined): string | null {
  if (!source) return null;
  if (typeof source === "string") {
    try {
      return JSON.stringify(normalizeValue(JSON.parse(source)));
    } catch {
      return null;
    }
  }
  return JSON.stringify(normalizeValue(source));
}

/**
 * 推导设计器页头状态标签语义，明确区分未保存、未发布草稿、有未发布修改和已发布一致。
 * @param input dirty 表示本地未保存，revision 小于 0 表示新建未保存，publishedVersion 为已发布版本号
 * @return 状态种类及对应的 Element Plus 标签语义色
 */
export function resolveDesignerStatus(input: {
  dirty: boolean;
  revision: number;
  publishedVersion: number;
  hasUnpublishedChanges: boolean;
}): { kind: DesignerPublishStatusKind; tagType: "warning" | "info" | "success" } {
  if (input.dirty) return { kind: "unsaved", tagType: "warning" };
  if (input.revision < 0) return { kind: "newDraft", tagType: "info" };
  if (input.publishedVersion <= 0) return { kind: "unpublishedDraft", tagType: "warning" };
  if (input.hasUnpublishedChanges) return { kind: "unpublishedChanges", tagType: "warning" };
  if (input.publishedVersion > 0) return { kind: "published", tagType: "success" };
  return { kind: "saved", tagType: "info" };
}
