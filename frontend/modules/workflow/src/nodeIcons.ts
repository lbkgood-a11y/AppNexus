import type { PlatformIconName } from "@appnexus/icons";
import type { Kind } from "./index";

/** 节点库、画布和属性栏共用同一套节点图标，确保相同节点类型在不同视图中的标识一致。 */
export const workflowNodeIcons: Record<Kind, PlatformIconName> = {
  START: "play",
  END: "stop",
  REVIEW: "user",
  HANDLE: "briefcase",
  ACTION: "lightning",
  WAIT: "history",
  CHOICE: "branch",
  MERGE: "merge",
  FORK: "organization",
  JOIN: "merge",
};
