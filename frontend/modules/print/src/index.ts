import {h,render} from "vue";
import {AppIcon} from "@appnexus/icons";
import { workbenchStyle } from "./workbenchStyle";
import { messagePayload } from "./messagePayload";
// 借用 Vite 的独立 IIFE 构建，确保转译辅助函数随脚本进入 iframe；这里不创建 Worker。
import frameEntryUrl from "./frameEntry?worker&url";
import { frameBootstrap } from "./frame";
import { copyTemplate, type PrintTemplate } from "./template";

import { createPrintId } from "./identifier";
export { createPrintId };
export { createBlankTemplate, copyTemplate, type PrintTemplate } from "./template";
export { type DesignContract, type DesignField } from "./authoring";

/** 打印管理 API 数据行；JSON 字段由服务端校验，领域页面不推断业务字段权限。 */
export interface PrintRow { id: string; [key: string]: unknown }
/** 模板草稿写入参数；revision=-1 表示新建。 */
export interface TemplateDraft { code:string; name:string; category:string; dataContract:string; scope:Record<string,unknown>; template:PrintTemplate; revision:number }
/** 设备写入参数；系统队列名称不等于客户端可提交的任意命令。 */
export interface DeviceDraft { code:string; name:string; siteCode:string; systemName:string; capabilities:Record<string,unknown>; enabled:boolean }
/** 应用层 HTTP 适配接口；租户、身份、CSRF 和幂等键由应用统一注入。 */
export interface PrintApi {
  /** 本人单据输出依赖检查；只是瞬时提示，正式提交继续授权和校验。 */
  preflight(documentId:string,mode:"PREVIEW"|"SILENT",deviceId?:string):Promise<{layer:string;status:string;reason:string}[]>;
  /** 统一输出：PREVIEW 仅生成 PDF，确认接口才会提交物理队列。 */
  createOutput(documentId:string,data:{mode:"SILENT"|"PREVIEW";deviceId:string|null;copies:number},requestId:string):Promise<PrintRow>;
  outputStatus(id:string):Promise<PrintRow>;
  outputPdf(id:string):Promise<Blob>;
  confirmOutput(id:string,deviceId:string,requestId:string):Promise<PrintRow>;
  /** 配置场景、手工单据与认证客户端队列；所有读写由宿主注入租户和 CSRF。 */
  scenes():Promise<PrintRow[]>;
  saveScene(id:string|undefined,data:Record<string,unknown>):Promise<PrintRow[]>;
  documents():Promise<PrintRow[]>;
  saveDocument(data:Record<string,unknown>):Promise<PrintRow[]>;
  printDocument(id:string,data:{deviceId:string|null;outputType:"PDF"|"PRINTER";copies:number},requestId:string):Promise<PrintRow>;
  clientQueues():Promise<Record<string,unknown>[]>;
  /** 服务端注册的设计字段与合成预览值，不包含真实业务数据。 */
  designContracts():Promise<import("./authoring").DesignContract[]>;
  /** 创建不可变租户字段契约，调整结构必须使用新的版本编码。 */
  createContract(data:import("./authoring").DesignContract):Promise<import("./authoring").DesignContract[]>;
  capabilities():Promise<string[]>; templates():Promise<PrintRow[]>; template(id:string):Promise<PrintRow>;
  saveTemplate(id:string|undefined,draft:TemplateDraft):Promise<PrintRow>; publish(id:string,revision:number):Promise<PrintRow>; versions(id:string):Promise<PrintRow[]>;
  devices():Promise<PrintRow[]>; saveDevice(id:string|undefined,draft:DeviceDraft):Promise<PrintRow>; jobs():Promise<PrintRow[]>; reprint(id:string,reason:string):Promise<PrintRow>;
  /** 下载当前租户已完成的 PDF；应用适配必须复用会话与错误处理。 */
  downloadPdf(id:string):Promise<Blob>;
  /** 将指定历史版本恢复为草稿，仍需显式发布；revision 为当前草稿锁版本。 */
  restoreVersion(id:string,version:number,revision:number):Promise<PrintRow>;
}

/** 接入期仅支持中文与英文；缺省中文，其他语言需先完成平台文案和上游翻译验证。 */
export interface DesignerOptions {
  /** 应用内受信任的原生 JSON 模板；不接受终端用户上传的任意模板。 */
  template: PrintTemplate;
  /** 上游语言代码，默认 cn；不创建独立平台语言状态。 */
  language?: "cn" | "en";
  /** 当前服务端字段契约；缺省时只展示未接入说明，不伪造业务接口。 */
  contract?: import("./authoring").DesignContract;
  /** 画布栏可容纳工具栏时返回中心点和宽度，单位为 iframe 内 CSS 像素；空间不足返回 null。 */
  onToolbarDock?: (bounds: {center:number;width:number} | null) => void;
}

/** 工作台只读状态；尺寸为 mm，缩放比例 1 表示 100%。 */
export interface DesignerState { rightWidth:number; selectionRevision:number; serialized:string; undo:boolean; redo:boolean; selected:number; clipboard:boolean; width:number; height:number; pages:number; zoom:number }

/** 隔离的设计会话；不暴露原始引擎、客户端连接、脚本执行或静默打印接口。 */
export interface PrintDesigner {
  /** 获取经过基础检查的模板副本；本方法不负责服务端保存和发布。 */
  snapshot(): Promise<PrintTemplate>;
  /** 读取实时历史、选中及纸张状态，不触发保存。 */
  state(): Promise<DesignerState>;
  /** 工作台命令使用固定白名单；缩放比例限制为 25%—200%。 */
  workspace(action: "zoom" | "fit" | "align" | "grid" | "gridSpacing" | "quickPanel" | "toolbarInTitle" | "ruler" | "copy" | "paste" | "delete", value?: number | string | boolean): Promise<void>;
  /** 使用经过基础检查的模板副本重建画布；用于平台属性面板，不暴露上游内部对象。 */
  replace(template: PrintTemplate): Promise<void>;
  /** 回退桥接层统一快照历史，覆盖原生拖拽及平台插入操作。 */
  undo(): Promise<void>;
  /** 重做桥接层统一快照历史；新编辑发生后清空未来历史。 */
  redo(): Promise<void>;
  /** 使用已授权数据在隔离文档预览；不是打印完成回执或 PDF 导出。 */
  preview(data: Record<string, unknown>): Promise<void>;
  /** 从预览返回设计画布。 */
  design(): Promise<void>;
  /** 删除 iframe、清除事件和待处理请求；可重复调用，销毁后不可继续操作。 */
  destroy(): void;
}

/**
 * 按需加载固定版本 HiPrint，在独立 iframe 中创建设计会话。
 * @param container 已连接文档且由调用方专用的容器，函数只增删自身 iframe。
 * @param options 模板与语言；加载及每个命令超时为 15 秒，不自动重试有副作用操作。
 * @returns 可预览与读取模板的会话；离开页面时必须调用 destroy。
 * @throws Error 模板不符合接入约束、容器无效、资源加载失败或调用超时。
 */
export async function createPrintDesigner(container: HTMLElement, options: DesignerOptions): Promise<PrintDesigner> {
  // iframe 无 Vue 应用上下文，序列化公共本地 SVG；不加载外部图标，不改变隔离脚本及 CSP。
  const iconHost=document.createElement("span");
  render(h("span",[h(AppIcon,{name:"collapsePanel",size:18,class:"panel-fold"}),h(AppIcon,{name:"expandPanel",size:18,class:"panel-unfold"})]),iconHost);
  const panelIcons=iconHost.innerHTML;
  render(null,iconHost);

  const template = copyTemplate(options.template);
  if (!container.isConnected) throw new Error("PRINT_CONTAINER_DETACHED");
  // ?url 将上游 UMD 作为本地静态资产提供，不在应用主窗口求值，也不依赖 CDN。
  const [{ default: engineUrl }, { default: cssUrl }, { default: jqueryUrl }, { default: barcodeUrl }, { default: bwipUrl }] = await Promise.all([
    import("vue-plugin-hiprint/dist/vue-plugin-hiprint.js?url"),
    import("vue-plugin-hiprint/dist/print-lock.css?url"),
    import("jquery/dist/jquery.min.js?url"),
    import("jsbarcode/dist/JsBarcode.all.min.js?url"),
    import("../node_modules/bwip-js/dist/bwip-js-min.js?url"),
  ]);
  // 由主窗口读取同站资产再转为 data URL，避免 opaque iframe 的本地网络访问限制。
  const readAsset = async (url: string, type: string): Promise<string> => {
    const response = await fetch(url, { credentials: "omit", signal: AbortSignal.timeout(15_000) });
    if (!response.ok) throw new Error("PRINT_ENGINE_LOAD_FAILED");
    const bytes = new Uint8Array(await response.arrayBuffer());
    let binary = "";
    for (const byte of bytes) binary += String.fromCharCode(byte);
    return `data:${type};base64,${btoa(binary)}`;
  };
  const [engine, css, jquery, barcode, bwip, frameEntry] = await Promise.all([
    readAsset(engineUrl, "text/javascript"), readAsset(cssUrl, "text/css"),
    readAsset(jqueryUrl, "text/javascript"), readAsset(barcodeUrl, "text/javascript"), readAsset(bwipUrl, "text/javascript"),
    // Vite 开发服务的 Worker 入口含 importScripts；开发模式直接使用未降级的桥接函数。
    import.meta.env.DEV ? undefined : readAsset(frameEntryUrl, "text/javascript"),
  ]);
  const channel = createPrintId();
  const frame = document.createElement("iframe");
  frame.title = options.language === "en" ? "Print designer" : "打印设计器";
  frame.setAttribute("sandbox", "allow-scripts");
  frame.setAttribute("referrerpolicy", "no-referrer");
  frame.style.cssText = "width:100%;height:100%;border:0;display:block";
  const pending = new Map<string, { resolve: (value: any) => void; reject: (error: Error) => void; timer: ReturnType<typeof setTimeout> }>();
  let themeTimer:ReturnType<typeof setInterval>|undefined;
  let destroyed = false;
  let readyResolve: () => void;
  let readyReject: (error: Error) => void;
  const ready = new Promise<void>((resolve, reject) => { readyResolve = resolve; readyReject = reject; });
  const readyTimer = setTimeout(() => readyReject(new Error("PRINT_ENGINE_TIMEOUT")), 15_000);
  const receive = (event: MessageEvent) => {
    // sandbox 为 opaque origin，不能靠 origin 授权；只接受指定窗口和随机会话标识。
    if (event.source !== frame.contentWindow || event.data?.channel !== channel) return;
    if (event.data.ready) readyResolve();
    else if (!event.data.id && event.data.error) readyReject(new Error("PRINT_ENGINE_LOAD_FAILED"));
    const dock = event.data.toolbarDock;
    if (dock === null) options.onToolbarDock?.(null);
    else if (dock && Number.isFinite(dock.center) && Number.isFinite(dock.width)
      && dock.width > 0 && dock.width / 2 <= dock.center && dock.center + dock.width / 2 <= frame.clientWidth + 1) {
      options.onToolbarDock?.({center:dock.center,width:dock.width});
    }
    const request = pending.get(event.data.id);
    if (!request) return;
    clearTimeout(request.timer);
    pending.delete(event.data.id);
    if (event.data.error) request.reject(new Error("PRINT_ENGINE_FAILURE"));
    else request.resolve(event.data.value);
  };
  window.addEventListener("message", receive);
  const destroy = () => {
    if (destroyed) return;
    destroyed = true;
    if(themeTimer)clearInterval(themeTimer);
    clearTimeout(readyTimer);
    window.removeEventListener("message", receive);
    frame.remove();
    for (const request of pending.values()) {
      clearTimeout(request.timer);
      request.reject(new Error("PRINT_DESIGNER_DESTROYED"));
    }
    pending.clear();
  };
  const command = (action: string, payload?: unknown): Promise<any> => {
    if (destroyed) return Promise.reject(new Error("PRINT_DESIGNER_DESTROYED"));
    const id = createPrintId();
    return new Promise((resolve, reject) => {
      const timer = setTimeout(() => { pending.delete(id); reject(new Error("PRINT_ENGINE_TIMEOUT")); }, 15_000);
      pending.set(id, { resolve, reject, timer });
      try { frame.contentWindow!.postMessage(messagePayload({ channel, id, action, payload }), "*"); }
      catch { clearTimeout(timer); pending.delete(id); reject(new Error("PRINT_DATA_NOT_SERIALIZABLE")); }
    });
  };
  const escape = (value: string) => value.replaceAll("&", "&amp;").replaceAll('"', "&quot;").replaceAll("<", "&lt;");
  // 上游依赖 eval，暂仅允许此隔离文档执行；不放宽主应用 CSP。网络连接与外部图片默认禁止。
  const policy = `default-src 'none'; script-src ${engine.startsWith("data:") ? "data:" : new URL(engine).origin} 'unsafe-inline' 'unsafe-eval'; style-src ${css.startsWith("data:") ? "data:" : new URL(css).origin} 'unsafe-inline'; img-src data: blob:; connect-src 'none'; font-src 'none'; base-uri 'none'; form-action 'none'`;
  // 隔离文档继承平台语义主题变量；纸张始终为白色以表达实际打印输出，不随深色主题反转。
  const theme=getComputedStyle(container);
  const token=(name:string,fallback:string)=>theme.getPropertyValue(name).trim()||fallback;
  const siteFont=theme.fontFamily.replace(/[<>]/g,"");
  const designerTheme=`:root{--site-font:${siteFont};--surface:${token("--el-bg-color","#fff")};--stage:${token("--el-fill-color-light","#f5f7fa")};--text:${token("--el-text-color-primary","#303133")};--muted:${token("--el-text-color-secondary","#606266")};--border:${token("--el-border-color-lighter","#e4e7ed")};--primary:${token("--el-color-primary","#409eff")};--primary-hover:${token("--el-color-primary-light-3","#79bbff")};--danger:${token("--el-color-danger","#f56c6c")};--primary-active:${token("--el-color-primary-dark-2","#337ecc")}}`;
  const designerLayout=`body{color:var(--text);background:var(--stage)}.side .prop-tab-items,.side .prop-tab-item,.side .hiprint-option-items,.side .hiprint-option-item,.side .hiprint-option-item-field{background-color:var(--surface);color:var(--text)}.side .prop-tab-item.active,.side .prop-tab-item.selected{color:var(--primary);border-color:var(--primary)}.side label,.side .hiprint-option-item-label{color:var(--muted)}.side input,.side select,.side textarea{background-color:var(--surface)!important;color:var(--text)!important;border-color:var(--border)!important}.side input:focus,.side select:focus,.side textarea:focus{border-color:var(--primary)!important}.hiprint-printElement.selected,.hiprint-printElement:hover{outline-color:var(--primary)}.hiprint-option-item-submitBtn{background:var(--primary)!important;border:1px solid var(--primary)!important;color:#fff!important;border-radius:4px;font-family:var(--site-font);padding:6px 14px;cursor:pointer}.hiprint-option-item-submitBtn:hover{background:var(--primary-hover)!important;border-color:var(--primary-hover)!important}.hiprint-option-item-submitBtn:active{background:var(--primary-active)!important;border-color:var(--primary-active)!important}.hiprint-option-item-submitBtn:focus-visible{outline:2px solid var(--primary);outline-offset:2px}html,body{height:100%;overflow:hidden}.workspace{height:100vh;min-height:0;grid-template-columns:240px minmax(0,1fr) 336px;background:var(--stage)}.side{font-family:var(--site-font);font-size:14px;line-height:1.6;height:100vh;overflow:auto;padding:16px;background:var(--surface);color:var(--text)}.side h2{position:sticky;top:-16px;z-index:2;margin:-16px -16px 16px;padding:16px;font-size:14px;font-weight:600;border-bottom:1px solid var(--border);background:var(--surface)}.left,.right{border-color:var(--border)}.right{grid-column:auto;border-top:0;border-left:1px solid var(--border)}.stage{min-width:0;height:100vh;overflow:auto;padding:32px 40px;background-image:radial-gradient(var(--border) .7px,transparent .7px);background-size:16px 16px}#designer,#preview{width:max-content;min-width:100%;min-height:100%;display:flex;justify-content:center;align-items:flex-start}.hiprint-printTemplate{flex:none;margin:0 auto!important}#preview[hidden],#designer[hidden]{display:none}.hiprint-printPaper{background:#fff;color:#000;box-shadow:0 1px 8px #00000016}.hiprint-printElement-type .title{font-size:14px;color:var(--muted);margin:16px 0 8px}.hiprint-printElement-type ul{gap:8px}.ep-draggable-item{min-height:36px;display:flex;align-items:center;justify-content:center;padding:8px 4px;border-color:var(--border);background:var(--surface);color:var(--text);font-family:var(--site-font);font-size:14px;transition:border-color .15s,background .15s}.ep-draggable-item:hover{color:var(--primary);border-color:var(--primary);background:var(--stage)}.hiprint-option-item-row{padding:0 0 12px;margin:0 0 12px;border-bottom:1px solid var(--border)}.hiprint-option-item-label{font-size:14px;color:var(--muted);line-height:1.6;padding-bottom:6px}.hiprint-option-item{min-width:0}.hiprint-option-item input,.hiprint-option-item select{max-width:100%;box-sizing:border-box}.hiprint-option-item-row{display:flow-root}.hiprint-option-item input,.hiprint-option-item select,.hiprint-option-item textarea{background:var(--surface);color:var(--text);border-color:var(--border);min-height:32px;font:inherit;outline:none}.hiprint-option-item input:focus,.hiprint-option-item select:focus{border-color:var(--primary)}.prop-tab-items{border-color:var(--border)}.prop-tab-item{font-size:12px;color:var(--muted)}@media(max-width:1000px){.workspace{grid-template-columns:160px minmax(0,1fr) 240px}.side{padding:12px}.stage{padding:20px}}@media(max-width:700px){.workspace{grid-template-columns:140px minmax(360px,1fr) 220px;width:max(100vw,720px)}.right{grid-column:auto;border-top:0;border-left:1px solid var(--border)}body{overflow-x:auto}}`;
  const frameScript = import.meta.env.DEV
    ? `<script>(${frameBootstrap.toString()})();</script>`
    : `<script src="${frameEntry}"></script>`;
  frame.srcdoc = `<!doctype html><html data-channel="${channel}" data-engine="${escape(engine)}"><head><meta charset="utf-8"><meta http-equiv="Content-Security-Policy" content="${escape(policy)}"><link rel="stylesheet" href="${escape(css)}"><style>:root{color-scheme:light;font:14px Arial,'Microsoft YaHei',sans-serif}*{box-sizing:border-box}body{margin:0;color:#303133;background:#f5f7fa}.workspace{display:grid;min-height:100vh;grid-template-columns:220px minmax(600px,1fr) 300px}.side{min-width:0;padding:14px;background:#fff}.left{border-right:1px solid #e4e7ed}.right{border-left:1px solid #e4e7ed}.side h2{margin:0 0 12px;font-size:15px}.stage{overflow:auto;padding:24px}.hiprint-printTemplate{margin:auto}#designer,#preview{min-height:calc(100vh - 48px)}#pagination{margin-top:12px}.hiprint-printElement-type{margin:0;padding:0;list-style:none}.hiprint-printElement-type>li{margin-bottom:14px}.hiprint-printElement-type .title{display:block;margin-bottom:6px;color:#606266;font-weight:600}.hiprint-printElement-type ul{display:grid;grid-template-columns:1fr 1fr;gap:6px;margin:0;padding:0;list-style:none}.ep-draggable-item{display:block;padding:8px;border:1px solid #dcdfe6;border-radius:4px;color:#303133;text-align:center;background:#fff;cursor:grab}.ep-draggable-item:hover{border-color:#409eff;color:#409eff}.hiprint-option-items{padding-bottom:12px}.hiprint-option-item-row{margin-bottom:10px}.hiprint-option-item-label{margin-bottom:4px;color:#606266}.hiprint-option-item input,.hiprint-option-item select,.hiprint-option-item textarea{max-width:100%;border:1px solid #dcdfe6;border-radius:4px;padding:6px}.prop-tab-items{display:flex;gap:4px;margin:0 0 12px;padding:0;border-bottom:1px solid #e4e7ed;list-style:none}.prop-tab-item{padding:8px 4px;cursor:pointer}@media(max-width:900px){.workspace{grid-template-columns:180px minmax(520px,1fr)}.right{grid-column:1/-1;border-top:1px solid #e4e7ed;border-left:0}}${designerTheme}${designerLayout}.workspace{position:relative;grid-template-columns:240px minmax(0,1fr) 300px}.panel-toggle{position:absolute;top:8px;z-index:5;background:var(--surface);color:var(--text);border:1px solid var(--border);border-radius:4px;width:28px;height:28px;cursor:pointer}.panel-toggle{display:flex;align-items:center;justify-content:center}.panel-toggle .panel-unfold{display:none}.left-collapsed #toggle-left .panel-fold,.right-collapsed #toggle-right .panel-fold{display:none}.left-collapsed #toggle-left .panel-unfold,.right-collapsed #toggle-right .panel-unfold{display:inline-block}.toggle-right svg{transform:scaleX(-1)}.toggle-left{left:4px}.toggle-right{right:4px}.side h2{padding-left:40px}.workspace.left-collapsed{grid-template-columns:0 minmax(0,1fr) 300px}.workspace.right-collapsed{grid-template-columns:240px minmax(0,1fr) 0}.workspace.left-collapsed.right-collapsed{grid-template-columns:0 minmax(0,1fr) 0}.left-collapsed .left,.right-collapsed .right{visibility:hidden;padding:0;overflow:hidden}#element-search{width:100%;padding:8px;margin-bottom:12px;background:var(--surface);color:var(--text);border:1px solid var(--border);border-radius:4px}.ep-draggable-item[hidden],[hidden]{display:none!important}.resource-tabs{display:flex;gap:4px;margin-bottom:16px;border-bottom:1px solid var(--border)}.resource-tabs button{flex:1;padding:10px 4px;border:0;background:var(--surface);color:var(--muted);cursor:pointer;font:inherit}.resource-tabs button[aria-pressed="true"]{color:var(--primary);border-bottom:2px solid var(--primary)}.capability-note{font-size:12px;line-height:1.7;color:var(--muted)}.source-group{margin:12px 0}.source-group summary{cursor:pointer;font-weight:600}.source-field{padding:6px 8px;color:var(--muted);overflow-wrap:anywhere}.stage.no-grid{background-image:none}.stage.no-ruler .hiprint_rul_wrapper{display:none}.ep-draggable-item svg{width:16px;height:16px;flex:none;margin-right:6px}.ep-draggable-item{justify-content:flex-start}.stage{touch-action:auto}button:focus-visible,input:focus-visible{outline:2px solid var(--primary);outline-offset:2px}@media(max-width:700px){.workspace{width:100%;grid-template-columns:140px minmax(0,1fr) 220px}.workspace.left-collapsed{grid-template-columns:0 minmax(0,1fr) 220px}.workspace.right-collapsed{grid-template-columns:140px minmax(0,1fr) 0}.side{padding:8px}.stage{padding:24px}.resource-tabs{flex-wrap:wrap}}${workbenchStyle}</style></head><body><div class="workspace"><button id="toggle-left" class="panel-toggle toggle-left" aria-expanded="true" aria-label="${options.language === "en" ? "Toggle resources" : "折叠或展开资源面板"}">${panelIcons}</button><button id="toggle-right" class="panel-toggle toggle-right" aria-expanded="true" aria-label="${options.language === "en" ? "Toggle properties" : "折叠或展开属性面板"}">${panelIcons}</button><aside class="side left" aria-labelledby="resource-title"><h2 id="resource-title">${options.language === "en" ? "Elements" : "打印元素"}</h2><div class="resource-tabs"><button data-tab="elements" aria-controls="resource-elements" aria-pressed="true">${options.language === "en" ? "Components" : "组件库"}</button><button data-tab="sources" aria-controls="resource-sources" aria-pressed="false">${options.language === "en" ? "Data sources" : "数据源"}</button></div><div id="resource-elements"><input id="element-search" type="search" aria-label="${options.language === "en" ? "Search elements" : "搜索组件"}" placeholder="${options.language === "en" ? "Search elements" : "搜索组件"}"><div id="elements"></div><p id="element-search-empty" class="capability-note" role="status" hidden>${options.language === "en" ? "No matching components" : "没有匹配的组件"}</p><p class="capability-note">${options.language === "en" ? "HTML and script callbacks cannot be saved under the current security policy." : "当前安全策略不允许保存 HTML 和脚本回调。"}</p></div><div id="resource-sources" hidden></div></aside><main class="stage"><div id="designer"></div><div id="preview" hidden></div><div id="pagination"></div></main><aside class="side right" aria-labelledby="property-title"><h2 id="property-title">${options.language === "en" ? "Properties" : "元素属性"}</h2><div class="resource-tabs"><button data-tab="settings" aria-controls="resource-settings" aria-pressed="true">${options.language === "en" ? "Properties" : "属性"}</button><button data-tab="binding" aria-controls="resource-binding" aria-pressed="false">${options.language === "en" ? "Data binding" : "数据绑定"}</button></div><div id="resource-settings"><div id="element-selection" role="status" hidden><strong class="element-selection-type"></strong><small class="element-selection-id"></small></div><p id="selection-hint" class="capability-note">${options.language === "en" ? "Select an element to edit its properties." : "选择画布元素以编辑对应属性。"}</p><div id="settings"></div></div><div id="resource-binding" hidden><p class="capability-note">${options.language === "en" ? "Use the native Field property for existing bindings. Source selection, formatting, date/number formats and null handling are planned; no binding engine is connected here." : "已有绑定请在原生属性中设置字段。数据来源选择、格式化、日期格式、数字格式与空值处理为规划能力，此处尚未接入绑定引擎。"}</p></div></aside></div><script src="${jquery}"></script><script src="${barcode}"></script><script src="${bwip}"></script>${frameScript}</body></html>`;
  container.append(frame);
  try {
    await ready;
    clearTimeout(readyTimer);
    await command("initialize", { template, language: options.language ?? "cn", contract: options.contract });
    // 隔离 iframe 无法继承宿主 CSS；读取实时计算值，只在主题变化时同步，不重建设计或清空历史。
    let previousTheme="";
    const syncTheme=()=>{
      if(destroyed)return;
      const current=getComputedStyle(container);
      const names:Record<string,string>={"--surface":"--el-bg-color","--stage":"--el-fill-color-light","--text":"--el-text-color-primary","--muted":"--el-text-color-secondary","--border":"--el-border-color-lighter","--primary":"--el-color-primary","--primary-hover":"--el-color-primary-light-3","--primary-active":"--el-color-primary-dark-2","--danger":"--el-color-danger","--content-padding":"--app-content-padding","--section-gap":"--app-section-gap","--control-radius":"--el-border-radius-base","--control-height":"--el-component-size","--control-font":"--el-font-size-base","--label-font":"--el-font-size-small","--control-text":"--el-text-color-regular","--control-border":"--el-border-color","--control-disabled":"--el-disabled-bg-color","--disabled-text":"--el-disabled-text-color","--control-placeholder":"--el-text-color-placeholder","--button-on-primary":"--el-color-white"};
      const values:Record<string,string|boolean>={"--site-font":current.fontFamily,dark:document.documentElement.classList.contains("dark")};
      for(const [target,source] of Object.entries(names)){
        const value=current.getPropertyValue(source).trim();
        if(value)values[target]=value;
      }
      const serialized=JSON.stringify(values);
      if(serialized!==previousTheme){previousTheme=serialized;void command("theme",values).catch(()=>{previousTheme=""})}
    };
    syncTheme();themeTimer=setInterval(syncTheme,500);
  } catch (error) { destroy(); throw error; }
  return {
    state: async () => command("state"),
    workspace: async (action, value) => { await command("workspace", { action, value }); },
    snapshot: async () => copyTemplate(await command("snapshot")),
    replace: async value => { await command("replace", copyTemplate(value)); },
    undo: async () => { await command("undo"); },
    redo: async () => { await command("redo"); },
    preview: async data => { await command("preview", data); },
    design: async () => { await command("design"); },
    destroy,
  };
}
