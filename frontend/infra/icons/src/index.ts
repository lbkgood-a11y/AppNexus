/// <reference types="unplugin-icons/types/vue" />

/** 图标入口携带虚拟 SVG 模块类型，供跨工作区源码消费者共同解析。 */
import { defineComponent, h, type PropType } from "vue";
import Information from "~icons/ri/error-warning-line";
import Edit from "~icons/ri/edit-line";
import Delete from "~icons/ri/delete-bin-line";
import FolderAdd from "~icons/ri/folder-add-line";
import CollapsePanel from "~icons/ri/sidebar-fold-line";
import ExpandPanel from "~icons/ri/sidebar-unfold-line";
import Folder from "~icons/ri/folder-3-line";
import Layers from "~icons/ri/stack-line";
// 系统信息时间采用现有 Remix Icon 本地 SVG，统一语义入口避免业务深层导入。
import History from "~icons/ri/time-line";
import User from "~icons/ri/user-3-line";
import Lock from "~icons/ri/lock-2-line";
import Sun from "~icons/ri/sun-line";
import Moon from "~icons/ri/moon-line";
import Monitor from "~icons/ri/computer-line";
import Globe from "~icons/ri/global-line";
import ArrowLeft from "~icons/ri/arrow-left-line";
import ArrowRight from "~icons/ri/arrow-right-line";
import Shield from "~icons/ri/shield-check-line";
import Home from "~icons/ri/home-4-line";
import Settings from "~icons/ri/settings-3-line";
import FileDownload from "~icons/ri/file-download-line";
import PdfFile from "~icons/ri/file-pdf-2-line";
import SpreadsheetFile from "~icons/ri/file-excel-2-line";
import ImageFile from "~icons/ri/image-2-line";
import FileUpload from "~icons/ri/upload-cloud-2-line";
import Search from "~icons/ri/search-line";
import Logout from "~icons/ri/logout-circle-r-line";
import Organization from "~icons/ri/organization-chart";
import Document from "~icons/ri/file-list-3-line";
import Preview from "~icons/ri/eye-line";
import SampleData from "~icons/ri/database-2-line";
import Play from "~icons/ri/play-line";
import Target from "~icons/ri/focus-3-line";
import Refresh from "~icons/ri/refresh-line";
import Density from "~icons/ri/line-height";
import Fullscreen from "~icons/ri/fullscreen-line";
import FullscreenExit from "~icons/ri/fullscreen-exit-line";
import ArrowUp from "~icons/ri/arrow-up-s-line";
import ArrowDown from "~icons/ri/arrow-down-s-line";
import Pin from "~icons/ri/pushpin-line";
import Drag from "~icons/ri/draggable";
import Add from "~icons/ri/add-line";
import Check from "~icons/ri/check-line";
import Close from "~icons/ri/close-line";
import AlignLeft from "~icons/ri/align-item-left-line";
import AlignRight from "~icons/ri/align-item-right-line";
import AlignTop from "~icons/ri/align-item-top-line";
import AlignBottom from "~icons/ri/align-item-bottom-line";
import AlignHorizontalCenter from "~icons/ri/align-item-horizontal-center-line";
import AlignVerticalCenter from "~icons/ri/align-item-vertical-center-line";

import Cursor from "~icons/ri/cursor-line";
import Hand from "~icons/ri/hand";
import Save from "~icons/ri/save-line";
import Send from "~icons/ri/send-plane-line";
import Undo from "~icons/ri/arrow-go-back-line";
import Redo from "~icons/ri/arrow-go-forward-line";
import Link from "~icons/ri/link";
import ExternalLink from "~icons/ri/external-link-line";
import Stop from "~icons/ri/stop-circle-line";
import Lightning from "~icons/ri/flashlight-line";
import Branch from "~icons/ri/git-branch-line";
import Merge from "~icons/ri/git-merge-line";
import Workflow from "~icons/ri/flow-chart";
import Briefcase from "~icons/ri/briefcase-4-line";

/** 平台语义图标映射；统一采用 Remix Icon 线性图标，由构建插件按需生成本地 SVG，不请求外部图标服务。 */
export const platformIcons = {
  history: History, information: Information, edit: Edit, delete: Delete, folderAdd: FolderAdd, collapsePanel: CollapsePanel, expandPanel: ExpandPanel, folder: Folder, layers: Layers, user: User, lock: Lock, sun: Sun, moon: Moon, monitor: Monitor,
  globe: Globe, arrowLeft: ArrowLeft, arrowRight: ArrowRight, shield: Shield, home: Home,
  settings: Settings, fileDownload: FileDownload, fileUpload: FileUpload, pdfFile: PdfFile,
  spreadsheetFile: SpreadsheetFile, imageFile: ImageFile, search: Search, logout: Logout, organization: Organization,
  document: Document, preview: Preview, sampleData: SampleData, play: Play, target: Target, refresh: Refresh, density: Density, fullscreen: Fullscreen, fullscreenExit: FullscreenExit,
  arrowUp: ArrowUp, arrowDown: ArrowDown, pin: Pin, drag: Drag, add: Add, check: Check,
  close: Close, cursor: Cursor, hand: Hand,
  save: Save, send: Send, undo: Undo, redo: Redo, link: Link, stop: Stop, lightning: Lightning, branch: Branch, merge: Merge, workflow: Workflow, briefcase: Briefcase,
  alignLeft: AlignLeft, alignRight: AlignRight, alignTop: AlignTop, alignBottom: AlignBottom,
  alignHorizontalCenter: AlignHorizontalCenter, alignVerticalCenter: AlignVerticalCenter,
  externalLink: ExternalLink
} as const;

/** 平台图标名称；业务模块使用语义名称，不依赖后台模板内部的 ReIcon 实现。 */
export type PlatformIconName = keyof typeof platformIcons;

/**
 * 平台共用图标组件，可直接用于页面、按钮及输入框插槽。
 * name 为语义图标名；size 为像素尺寸，默认 20；label 为可选的无障碍描述。
 * 装饰图标不设置 label，自动对辅助技术隐藏；独立表达含义的图标应提供中文 label。
 */
export const AppIcon = defineComponent({
  name: "AppIcon",
  inheritAttrs: false,
  props: {
    name: { type: String as PropType<PlatformIconName>, required: true },
    size: { type: Number, default: 20 },
    label: { type: String, default: "" }
  },
  setup(props, { attrs }) {
    return () => h(platformIcons[props.name], {
      ...attrs, width: props.size, height: props.size,
      "aria-hidden": props.label ? undefined : "true",
      "aria-label": props.label || undefined,
      role: props.label ? "img" : undefined,
      style: [{ flexShrink: 0, verticalAlign: "middle" }, attrs.style]
    });
  }
});
