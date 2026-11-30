import type { DesignField } from "./authoring";

/**
 * iframe 内执行的桥接入口；由独立脚本打包，运行在无同源权限的 sandbox 内。
 * 上游直接修改 window、document 和 jQuery，独立文档可避免污染应用壳和遗留全局事件。
 */
export function frameBootstrap(): void {
  const scope = window as unknown as Record<string, any>;
  // bwip-js 浏览器包导出 bwipjs，而 HiPrint UMD 依赖键为 bwip-js；须在引擎求值前适配。
  scope["bwip-js"]=scope.bwipjs;
  const channel = document.documentElement.dataset.channel!;
  const send = (message: Record<string, unknown>) => parent.postMessage({ channel, ...message }, "*");
  // 上游在模块求值时重设 autoConnect 并注册 ready 回调，故在加载前锁定为 false。
  Object.defineProperty(window, "autoConnect", { configurable: false, get: () => false, set: () => {} });
  // UMD 在求值时读取可选依赖；本期明确禁用连接和图片式 PDF，不加载这些旧依赖。
  const disabled = () => { throw new Error("PRINT_CAPABILITY_DISABLED"); };
  scope.io = { io: disabled };
  scope.jspdf = { jsPDF: disabled };
  scope.canvg = {};
  // 上游读取本地展示偏好；opaque 文档无持久存储权限，仅提供会话内存替身。
  const values = new Map<string, string>();
  Object.defineProperty(window, "localStorage", { value: {
    getItem: (key: string) => values.get(key) ?? null,
    setItem: (key: string, value: string) => values.set(key, String(value)),
    removeItem: (key: string) => values.delete(key),
    clear: () => values.clear(),
  } });
  const search = document.querySelector<HTMLInputElement>("#element-search");
  const searchEmpty = document.getElementById("element-search-empty");
  /** 仅切换现有组件的可见性，保留原生拖拽事件。折叠时图标栏仍提供完整组件集，展开后恢复搜索。 */
  function filterElements() {
    const collapsed = document.querySelector(".workspace")?.classList.contains("left-collapsed");
    const query = collapsed ? "" : (search?.value ?? "").trim().toLocaleLowerCase();
    let hasResults = false;
    for (const group of document.querySelectorAll<HTMLElement>("#elements section")) {
      const groupMatches = group.querySelector(".title")?.textContent?.toLocaleLowerCase().includes(query);
      for (const item of group.querySelectorAll<HTMLElement>("li")) {
        const element = item.querySelector(".ep-draggable-item");
        const text = `${element?.textContent ?? ""} ${element?.getAttribute("tid") ?? ""}`;
        item.hidden = !groupMatches && !text.toLocaleLowerCase().includes(query);
      }
      group.hidden = !group.querySelector("li:not([hidden])");
      hasResults ||= !group.hidden;
    }
    if (searchEmpty) searchEmpty.hidden = !query || hasResults;
  }
  search?.addEventListener("input", filterElements);
  // 折叠仅改变工作区列宽，纸张坐标与引擎缩放均不参与计算。
  for (const side of ["left", "right"]) {
    document.getElementById(`toggle-${side}`)?.addEventListener("click", event => {
      const collapsed = document.querySelector(".workspace")!.classList.toggle(`${side}-collapsed`);
      (event.currentTarget as HTMLButtonElement).setAttribute("aria-expanded", String(!collapsed));
      if (side === "left") filterElements();
    });
  }
  // iframe 内仅复用上游挂载点；标签切换不销毁属性控件，保留实时更新约定。
  document.querySelectorAll<HTMLButtonElement>("[data-tab]").forEach(button => {
    button.addEventListener("click", () => {
      const group = button.parentElement!;
      group.querySelectorAll<HTMLButtonElement>("[data-tab]").forEach(peer => {
        const active = peer === button;
        peer.setAttribute("aria-pressed", String(active));
        document.getElementById(`resource-${peer.dataset.tab}`)!.hidden = !active;
      });
    });
  });
  const stage = document.querySelector<HTMLElement>(".stage");
  // 中键拖动仅滚动工作区，不截获左键元素选择、框选或拖拽。
  let pan: { x:number; y:number; left:number; top:number } | undefined;
  stage?.addEventListener("pointerdown", event => {
    if (event.button !== 1) return;
    event.preventDefault(); stage.setPointerCapture(event.pointerId);
    pan = { x:event.clientX, y:event.clientY, left:stage.scrollLeft, top:stage.scrollTop };
  });
  stage?.addEventListener("pointermove", event => {
    if (pan) { stage.scrollLeft = pan.left + pan.x - event.clientX; stage.scrollTop = pan.top + pan.y - event.clientY; }
  });
  stage?.addEventListener("pointerup", () => { pan = undefined; });
  stage?.addEventListener("pointercancel", () => { pan = undefined; });
  const workspaceRoot = document.querySelector<HTMLElement>(".workspace");
  // 窄视口初次进入时收起两侧；用户仍可独立展开，不改变模板或缩放比例。
  if (workspaceRoot && window.innerWidth < 1100) {
    workspaceRoot.classList.add("left-collapsed","right-collapsed");
    for (const side of ["left","right"]) document.getElementById(`toggle-${side}`)?.setAttribute("aria-expanded","false");
  }
  // 工具栏由宿主渲染。观察实际画布和资源栏尺寸，使折叠、拖宽和窗口缩放都能重新定位。
  if (stage && workspaceRoot && typeof ResizeObserver !== "undefined") {
    let lastDock = "";
    const observer = new ResizeObserver(() => {
      const {left,width} = stage.getBoundingClientRect();
      // 400px 可容纳收起选区和对齐按钮的单行工具栏，再窄时由宿主外排。
      const dock = width >= 400 ? {center:left + width / 2,width} : null;
      workspaceRoot.classList.toggle("toolbar-docked",dock !== null);
      const serialized = JSON.stringify(dock);
      if (serialized !== lastDock) {
        lastDock = serialized;
        send({toolbarDock:dock});
      }
    });
    observer.observe(stage);
    const resources = workspaceRoot.querySelector(".side.left");
    if (resources) observer.observe(resources);
  }
  /** 拖动仅设置外壳列宽；资源栏 180—300px、属性栏 320—440px，并为画布保留至少 400px。 */
  for (const side of ["left","right"]) {
    if (!workspaceRoot) break;
    const handle = document.createElement("div"); handle.className = `panel-resize resize-${side}`;
    handle.setAttribute("role","separator"); handle.setAttribute("aria-orientation","vertical");handle.tabIndex=0;
    handle.setAttribute("aria-label",side==='left'?"Resize resources / 调整资源栏宽度":"Resize properties / 调整属性栏宽度");
    handle.setAttribute("aria-valuemin",side==='left'?"180":"320");handle.setAttribute("aria-valuemax",side==='left'?"300":"440");
    const resize = (delta:number) => {
      const panel = document.querySelector<HTMLElement>(`.side.${side}`)!;
      const other = document.querySelector<HTMLElement>(`.side.${side==='left'?'right':'left'}`)!;
      const max = Math.max(side==='left'?180:320, Math.min(side==='left'?300:440, workspaceRoot.clientWidth-other.getBoundingClientRect().width-400));
      const width=Math.max(side==='left'?180:320,Math.min(max,panel.getBoundingClientRect().width+delta));
      workspaceRoot.style.setProperty(side==='left'?"--resources-width":"--properties-width",`${width}px`);
      handle.setAttribute("aria-valuenow",String(Math.round(width)));
    };
    handle.addEventListener("keydown", event => {
      if(event.key!=="ArrowLeft"&&event.key!=="ArrowRight")return;
      event.preventDefault();resize((event.key==="ArrowRight"?16:-16)*(side==='left'?1:-1));
    });
    handle.addEventListener("pointerdown", event => {
      event.preventDefault();handle.setPointerCapture(event.pointerId);let x=event.clientX;
      const move=(current:PointerEvent)=>{resize((current.clientX-x)*(side==='left'?1:-1));x=current.clientX};
      const finish=()=>{handle.removeEventListener("pointermove",move);handle.removeEventListener("pointerup",finish);handle.removeEventListener("pointercancel",finish)};
      handle.addEventListener("pointermove",move);handle.addEventListener("pointerup",finish);handle.addEventListener("pointercancel",finish);
    });
    workspaceRoot.append(handle);
  }
  /** 只整理原生属性页的直属字段和按钮。移动已有节点，保留 HiPrint 持有的控件引用与事件。 */
  const settingsRoot = document.getElementById("settings");
  const selectionSummary = document.getElementById("element-selection");
  type DesignElement = {id?: string; printElementType?: {type?: string; title?: string}};
  let propertyElement: DesignElement | undefined;
  let previousTextSelection: DesignElement | undefined;
  let unbindElementSummary: (() => void) | undefined;
  /** 元素身份取自 HiPrint 选中事件。引擎 ID 仅供当前设计会话识别，不写入模板。 */
  function bindElementSummary(current: {getPrintElementSelectEventKey():string;getBuildCustomOptionSettingEventKey():string}) {
    unbindElementSummary?.();
    previousTextSelection = undefined;
    const events = scope.hinnn?.event;
    if (!selectionSummary || !events) return;
    const selectedKey = current.getPrintElementSelectEventKey();
    const paperKey = current.getBuildCustomOptionSettingEventKey();
    const clear = () => { propertyElement = undefined; selectionSummary.hidden = true; };
    const show = ({printElement}: {printElement?: DesignElement}) => {
      if (!printElement?.id || !printElement.printElementType?.type) return clear();
      propertyElement = printElement;
      const english = document.documentElement.lang === "en";
      const type = printElement.printElementType.type;
      const names:Record<string,[string,string]> = {
        text:["文本","Text"], longText:["长文本","Long text"], image:["图片","Image"], table:["表格","Table"],
        hline:["横线","Horizontal line"], vline:["竖线","Vertical line"], rect:["矩形","Rectangle"], oval:["椭圆","Ellipse"],
        barcode:["条形码","Barcode"], qrcode:["二维码","QR code"], html:["HTML","HTML"]
      };
      selectionSummary.querySelector(".element-selection-type")!.textContent = names[type]?.[english ? 1 : 0] || printElement.printElementType.title || type;
      selectionSummary.querySelector(".element-selection-id")!.textContent = `ID: ${printElement.id}`;
      selectionSummary.hidden = false;
    };
    events.on(selectedKey, show);
    events.on(paperKey, clear);
    events.on("clearSettingContainer", clear);
    unbindElementSummary = () => {
      events.off(selectedKey, show);
      events.off(paperKey, clear);
      events.off("clearSettingContainer", clear);
      clear();
    };
  }
  // 隔离文档复用本地 Remix Icon 路径，无需加载图标服务。
  const controlIcons:Record<string,string> = {
    decrease:"M5 11v2h14v-2z",
    increase:"M11 11V5h2v6h6v2h-6v6h-2v-6H5v-2z",
    bold:"M8 11h4.5a2.5 2.5 0 0 0 0-5H8zm10 4.5a4.5 4.5 0 0 1-4.5 4.5H6V4h6.5a4.5 4.5 0 0 1 3.256 7.606A4.5 4.5 0 0 1 18 15.5M8 13v5h5.5a2.5 2.5 0 0 0 0-5z",
    left:"M3 4h18v2H3zm0 15h14v2H3zm0-5h18v2H3zm0-5h14v2H3z",
    center:"M3 4h18v2H3zm2 15h14v2H5zm-2-5h18v2H3zm2-5h14v2H5z",
    right:"M3 4h18v2H3zm4 15h14v2H7zm-4-5h18v2H3zm4-5h14v2H7z",
    justify:"M3 4h18v2H3zm0 15h18v2H3zm0-5h18v2H3zm0-5h18v2H3z",
    top:"M3 3h18v2H3zm5 8v10H6V11H3l4-4l4 4zm10 0v10h-2V11h-3l4-4l4 4z",
    middle:"M3 11h18v2H3zm15 7v3h-2v-3h-3l4-4l4 4zM8 18v3H6v-3H3l4-4l4 4zM18 6h3l-4 4l-4-4h3V3h2zM8 6h3l-4 4l-4-4h3V3h2z",
    bottom:"M3 19h18v2H3zm5-6h3l-4 4l-4-4h3V3h2zm10 0h3l-4 4l-4-4h3V3h2z",
    reset:"M5.463 4.433A9.96 9.96 0 0 1 12 2c5.523 0 10 4.477 10 10c0 2.136-.67 4.116-1.81 5.74L17 12h3A8 8 0 0 0 6.46 6.228zm13.074 15.134A9.96 9.96 0 0 1 12 22C6.477 22 2 17.523 2 12c0-2.136.67-4.116 1.81-5.74L7 12H4a8 8 0 0 0 13.54 5.772z"
  };
  /** 编辑辅助按钮只写入上游已有选项并触发同一 change 事件，原属性序列化及校验保持不变。 */
  function enhanceProperty(field:HTMLElement,label:string,english:boolean) {
    const container = field.querySelector<HTMLElement>(":scope > .hiprint-option-item-field");
    if (!container) return;
    const color = /^(字体颜色|文本颜色|背景颜色|背景色|边框颜色|Font Color|Text Color|Background Color|Border Color)$/i.test(label);
    if (color) {
      const input = container.querySelector<HTMLInputElement>(".minicolors-input");
      if (!input) return;
      field.classList.add("property-enhanced", "property-color");
      input.setAttribute("aria-label", label);
      input.placeholder = english ? "Default" : "默认";
      return;
    }
    const select = container.querySelector<HTMLSelectElement>(":scope > select");
    if (!select || select.disabled) return;
    const size = /^(字体大小|字号|Font Size)$/i.test(label);
    const weight = /^(字体粗细|字重|Font Weight)$/i.test(label);
    const horizontal = /^(左右对齐|文本对齐|对齐|Justified|Text Align|Horizontal Align|Align)$/i.test(label);
    const vertical = /^(上下对齐|Vertical Align)$/i.test(label);
    if (!size && !weight && !horizontal && !vertical) return;
    const options = Array.from(select.options).filter(option => !option.disabled);
    const alignments = options.map(option => ({option, icon: option.value || (vertical ? "top" : "reset")}));
    if ((horizontal || vertical) && !alignments.every(({icon}) => controlIcons[icon])) return;
    if (weight && !options.some(option => option.value === "bold")) return;
    const group = document.createElement("div");
    group.className = "property-control-buttons";
    group.setAttribute("role", "group");
    group.setAttribute("aria-label",label);
    select.setAttribute("aria-label",label);
    field.classList.add("property-enhanced");
    const setValue = (value:string) => {
      if (select.value === value) return;
      select.value = value;
      select.dispatchEvent(new Event("change",{bubbles:true}));
    };
    const button = (icon:string, name:string, activate:()=>void) => {
      const target = document.createElement("button");
      target.type = "button";
      target.title = name;
      target.setAttribute("aria-label",name);
      const svg = document.createElementNS("http://www.w3.org/2000/svg","svg");
      svg.setAttribute("viewBox","0 0 24 24");
      svg.setAttribute("aria-hidden","true");
      const path = document.createElementNS("http://www.w3.org/2000/svg","path");
      path.setAttribute("d",controlIcons[icon]);
      svg.append(path);
      target.append(svg);
      target.addEventListener("click",activate);
      group.append(target);
      return target;
    };
    if (size) {
      group.classList.add("property-size-stepper");
      const values = options.filter(option => option.value && Number.isFinite(Number(option.value))).sort((a,b) => Number(a.value)-Number(b.value));
      const descending = values.slice().reverse();
      // 缺省字号按当前画布内容计算，CSS 像素转为 pt；未渲染时使用 12pt 作为步进基准。
      const currentSize = () => {
        if (select.value) return Number(select.value);
        const content = document.querySelector("#designer .hiprint-printElement:has(.resize-panel.selected) .hiprint-printElement-content");
        return content ? parseFloat(getComputedStyle(content).fontSize)*.75 : 12;
      };
      const next = (increase:boolean) => increase ? values.find(option => Number(option.value) > currentSize())
        : descending.find(option => Number(option.value) < currentSize());
      const decrease = button("decrease",english ? "Decrease font size" : "减小字号",() => {const option=next(false);if(option)setValue(option.value)});
      group.append(select);
      const increase = button("increase",english ? "Increase font size" : "增大字号",() => {const option=next(true);if(option)setValue(option.value)});
      const sync = () => {decrease.disabled=!next(false);increase.disabled=!next(true);};
      select.addEventListener("change",sync);
      sync();
    } else if (weight) {
      const bold = button("bold",english ? "Bold" : "粗体",() => setValue(select.value === "bold" ? "" : "bold"));
      group.append(select);
      const sync = () => bold.setAttribute("aria-pressed",String(select.value === "bold"));
      select.addEventListener("change",sync);
      sync();
    } else {
      select.hidden = true;
      for (const {option,icon} of alignments) {
        const target = button(icon,option.label.trim(),() => setValue(option.value));
        const sync = () => target.setAttribute("aria-pressed",String(select.value === option.value));
        select.addEventListener("change",sync);
        sync();
      }
    }
    container.append(group);
  }
  if (settingsRoot) {
    const observer = new MutationObserver(() => {
      if (!settingsRoot.childElementCount && selectionSummary) selectionSummary.hidden = true;
      const english = document.documentElement.lang === "en";
      const commonField = /^(字体|字体大小|字号|字体粗细|字重|字体颜色|文本颜色|文本修饰|对齐|文本对齐|左右对齐|上下对齐|Font|Font Size|Font Weight|Font Color|Text Color|Text Decoration|Justified|Align|Text Align|Horizontal Align|Vertical Align)$/i;
      const fillField = /^(背景颜色|背景色|填充|Border(?: .+)?|Background Color|Fill|边框.*|[左右上下]边框|线宽|线型|Line Width|Line Style)$/i;
      const labelFor = (field: Element) => field.querySelector(":scope > .hiprint-option-item-label")?.textContent?.trim() ?? "";
      // 仅把已存在的常用样式及边框字段移入基础页，保留上游控件引用、标签页索引及高级配置。
      for (const tabs of settingsRoot.querySelectorAll(".prop-tabs")) {
        const panes = Array.from(tabs.querySelectorAll(":scope > .hiprint-option-items"));
        const basic = panes.find(pane => /^(基础|Basic)$/i.test((pane as HTMLElement).dataset.title ?? ""));
        if (!basic) continue;
        for (const pane of panes) {
          const paneTitle = (pane as HTMLElement).dataset.title ?? "";
          if (!/^(样式|Style|边框|Border)$/i.test(paneTitle)) continue;
          for (const field of pane.querySelectorAll<HTMLElement>(":scope > .hiprint-option-item")) {
            const label = labelFor(field);
            // 英文边线开关在边框页只显示 Left/Right/Top/Bottom，由来源页确定语义。
            if (/^Border$/i.test(paneTitle) && /^(left|right|top|bottom)$/i.test(label)) field.dataset.propertyBorder = "true";
            if (commonField.test(label) || fillField.test(label) || field.dataset.propertyBorder) basic.append(field);
          }
        }
      }
      const names = english ? ["Basics", "Position & size", "Common settings", "Border & fill", "Print rules", "Page numbers", "Headers & footers", "Offsets & layout"]
        : ["基础属性", "位置与尺寸", "常用设置", "边框与填充", "打印规则", "页码", "页眉与页脚", "偏移与版式"];
      for (const owner of settingsRoot.querySelectorAll(".hiprint-option-items, .prop-tabs")) {
        const fields = owner.querySelectorAll<HTMLElement>(":scope > .hiprint-option-item:has(> .hiprint-option-item-label):not(:has(> .hiprint-option-title))");
        // HiPrint 的纸张表单包含方向字段；识别后将打印规则和页码排在前面。
        const paperOptions = Array.from(fields).some(field =>
          /纸张方向|paper orientation/i.test(field.querySelector(".hiprint-option-item-label")?.textContent ?? ""));
        const sectionOrder = paperOptions ? [4, 5, 2, 0, 1, 3, 6, 7] : [0, 2, 3, 1, 4, 5, 6, 7];
        for (const field of fields) {
          const label = field.querySelector(".hiprint-option-item-label")?.textContent?.trim() ?? "";
          const index = /页码|page number/i.test(label) ? 5
            : /页眉|页脚|页尾|footer|page header|^(first|last|odd|even) page$/i.test(label) ? 6
            : /偏移|面板布局|面板排列|版式|水印|offset|panel (layout|arrangement)|watermark/i.test(label) ? 7
            : /分页|纸张方向|打印|奇数|偶数|首页|尾页|page|print|orientation/i.test(label) ? 4
            : field.dataset.propertyBorder || fillField.test(label) || /边框|背景|border|background/i.test(label) ? 3
            : commonField.test(label) || /字体|字号|颜色|加粗|斜体|对齐|行高|间距|font|color|align|line height/i.test(label) ? 2
            : /宽[高度]|高度|坐标|位置|width|height|coordinate|position|left|top/i.test(label) ? 1 : 0;
          let section = owner.querySelector(`:scope > [data-property-section="${index}"]`);
          if (!section) {
            const details = document.createElement("details");
            // 页眉页脚和偏移属于低频设置，默认折叠；用户展开后保留当前表单的选择。
            details.open = index < 6;
            details.className = "property-section";
            details.dataset.propertySection = String(index);
            const title = document.createElement("summary");
            title.textContent = paperOptions && index === 2 ? (english ? "Font & text" : "字体与文本") : names[index];
            const body = document.createElement("div");
            body.className = "property-fields";
            details.append(title, body);
            const next = Array.from(owner.children).find(child =>
              child.classList.contains("property-actions") || sectionOrder.indexOf(Number((child as HTMLElement).dataset.propertySection)) > sectionOrder.indexOf(index));
            owner.insertBefore(details, next ?? null);
            section = details;
          }
          section.querySelector(".property-fields")!.append(field);
          if (owner.closest(".prop-tabs")) enhanceProperty(field,label,english);
        }
        const buttons = owner.querySelectorAll(":scope > .hiprint-option-item-settingBtn");
        if (buttons.length) {
          const actions = owner.querySelector(":scope > .property-actions") ?? document.createElement("div");
          actions.className = "property-actions";
          actions.append(...buttons);
          owner.append(actions);
        }
      }
    });
    observer.observe(settingsRoot, {childList: true, subtree: true});
  }
  let template: any;
  let zoom = 1;
  /** 记录元素交互以切换面板，选中集合由 HiPrint 维护。 */
  let selectionRevision=0;
  document.getElementById("designer")?.addEventListener("click",event=>{
    if((event.target as HTMLElement).closest(".hiprint-printElement"))selectionRevision++;
  });
  /** HiPrint 的选框可能先于原生点击事件更新。只在引擎切换到新的单个文本选区时补发属性事件。 */
  function synchronizeTextProperties(selected: DesignElement[]) {
    const element = selected.length === 1 ? selected[0] : undefined;
    const type = element?.printElementType?.type;
    const text = type === "text" || type === "longText" ? element : undefined;
    const changed = text !== previousTextSelection;
    previousTextSelection = text;
    if (!text || !changed || text === propertyElement) return;
    scope.hinnn.event.trigger(template.getPrintElementSelectEventKey(), {printElement:text});
    selectionRevision++;
  }
  // 剪贴板仅保存在本次隔离会话内，不读写系统剪贴板或浏览器存储。
  let clipboard:any[] = [];
  /** 仅调用上游 zoom，第二参数 false 防止视图缩放写入模板 JSON；所有面板保持一致。 */
  const applyZoom = (value:number) => {
    zoom = Math.max(.25, Math.min(2, value));
    for (const panel of template.printPanels) {
      const savedScale = panel.scale; panel.zoom(zoom, false); panel.scale = savedScale;
    }
  };
  /** 分组移动已有节点，tid 和拖拽事件保持原样；未知扩展收纳到基础组件。 */
  const organize = (english:boolean) => {
    const root = document.getElementById("elements");
    if (!root) return;
    const nodes = Array.from(root.querySelectorAll<HTMLElement>(".ep-draggable-item"));
    const groups = [english?"Basic":"基础组件", english?"Tables":"表格组件", english?"Helpers":"辅助组件", english?"Codes":"编码组件"];
    const containers = groups.map(title => {
      const section = document.createElement("section"), heading = document.createElement("h3"), list = document.createElement("ul");
      section.className = "hiprint-printElement-type"; heading.className = "title"; heading.textContent = title;
      section.append(heading,list); return { section,list };
    });
    // 本地 Remix Icon SVG 与平台保持同一来源，不请求外部图标服务。
    const icons:Record<string,string> = {"text": "<path fill=\"currentColor\" d=\"M13 6v15h-2V6H5V4h14v2z\"/>", "image-line": "<path fill=\"currentColor\" d=\"M2.992 21A.993.993 0 0 1 2 20.007V3.993A1 1 0 0 1 2.992 3h18.016c.548 0 .992.445.992.993v16.014a1 1 0 0 1-.992.993zM20 15V5H4v14L14 9zm0 2.828l-6-6L6.828 19H20zM8 11a2 2 0 1 1 0-4a2 2 0 0 1 0 4\"/>", "file-text-line": "<path fill=\"currentColor\" d=\"M21 8v12.993A1 1 0 0 1 20.007 22H3.993A.993.993 0 0 1 3 21.008V2.992C3 2.455 3.449 2 4.002 2h10.995zm-2 1h-5V4H5v16h14zM8 7h3v2H8zm0 4h8v2H8zm0 4h8v2H8z\"/>", "table-line": "<path fill=\"currentColor\" d=\"M4 8h16V5H4zm10 11v-9h-4v9zm2 0h4v-9h-4zm-8 0v-9H4v9zM3 3h18a1 1 0 0 1 1 1v16a1 1 0 0 1-1 1H3a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1\"/>", "code-box-line": "<path fill=\"currentColor\" d=\"M3 3h18a1 1 0 0 1 1 1v16a1 1 0 0 1-1 1H3a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1m1 2v14h16V5zm16 7l-3.535 3.536l-1.415-1.415L17.172 12L15.05 9.879l1.415-1.415zM6.828 12l2.122 2.121l-1.414 1.415L4 12l3.536-3.536L8.95 9.88zm4.416 5H9.116l3.64-10h2.128z\"/>", "separator": "<path fill=\"currentColor\" d=\"M2 11h2v2H2zm4 0h12v2H6zm14 0h2v2h-2z\"/>", "layout-column-line": "<path fill=\"currentColor\" d=\"M11 5H5v14h6zm2 0v14h6V5zM4 3h16a1 1 0 0 1 1 1v16a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1\"/>", "rectangle-line": "<path fill=\"currentColor\" d=\"M3 4h18a1 1 0 0 1 1 1v14a1 1 0 0 1-1 1H3a1 1 0 0 1-1-1V5a1 1 0 0 1 1-1m1 2v12h16V6z\"/>", "checkbox-blank-circle-line": "<path fill=\"currentColor\" d=\"M12 22C6.477 22 2 17.523 2 12S6.477 2 12 2s10 4.477 10 10s-4.477 10-10 10m0-2a8 8 0 1 0 0-16a8 8 0 0 0 0 16\"/>", "barcode-line": "<path fill=\"currentColor\" d=\"M2 4h2v16H2zm4 0h1v16H6zm2 0h2v16H8zm3 0h2v16h-2zm3 0h2v16h-2zm3 0h1v16h-1zm2 0h3v16h-3z\"/>", "qr-code-line": "<path fill=\"currentColor\" d=\"M16 17v-1h-3v-3h3v2h2v2h-1v2h-2v2h-2v-3h2v-1zm5 4h-4v-2h2v-2h2zM3 3h8v8H3zm2 2v4h4V5zm8-2h8v8h-8zm2 2v4h4V5zM3 13h8v8H3zm2 2v4h4v-4zm13-2h3v2h-3zM6 6h2v2H6zm0 10h2v2H6zM16 6h2v2h-2z\"/>"};
    for (const node of nodes) {
      const tid = node.getAttribute("tid") ?? "";
      const group = /table/i.test(tid)?1:/hline|vline|rect|oval/i.test(tid)?2:/barcode|qrcode/i.test(tid)?3:0;
      const name = /qrcode/i.test(tid)?"qr-code-line":/barcode/i.test(tid)?"barcode-line":/image/i.test(tid)?"image-line":/table/i.test(tid)?"table-line":/html/i.test(tid)?"code-box-line":/longText/i.test(tid)?"file-text-line":/hline/i.test(tid)?"separator":/vline/i.test(tid)?"layout-column-line":/rect/i.test(tid)?"rectangle-line":/oval/i.test(tid)?"checkbox-blank-circle-line":"text";
      const svg = document.createElementNS("http://www.w3.org/2000/svg", "svg"); svg.setAttribute("viewBox","0 0 24 24"); svg.setAttribute("fill","currentColor"); svg.setAttribute("aria-hidden","true"); svg.innerHTML = icons[name] ?? icons.text;
      node.title = node.textContent?.trim() ?? "";
      node.prepend(svg);
      const item = document.createElement("li"); item.append(node); containers[group].list.append(item);
    }
    root.replaceChildren(...containers.filter(group=>group.list.childElementCount).map(group=>group.section));
  };
  /** 契约文案一律通过 textContent 写入，服务端字段不能注入隔离文档 HTML。 */
  const sources = (contract:any, english:boolean) => {
    const root = document.getElementById("resource-sources"); if (!root) return;
    root.replaceChildren();
    const hint = document.createElement("p"); hint.className = "capability-note";
    hint.textContent = contract ? (english?"Registered design fields · preview values are examples":"已注册设计字段 · 预览值为示例数据") : (english?"No data contract selected. Select one in template settings.":"尚未选择数据契约，请在模板设置中选择。") ;
    root.append(hint);
    /** 字段显示名称与稳定键分行呈现；普通字段无需再次展开。 */
    const fieldRow = (field:DesignField) => {
      const row = document.createElement("div");
      const label = document.createElement("span"), key = document.createElement("small");
      row.className = "source-field";
      label.textContent = english ? field.labelEn : field.labelZh;
      key.textContent = field.key;
      row.append(label,key);
      return row;
    };
    for (const field of contract?.fields ?? []) {
      if (!field.columns?.length) {
        root.append(fieldRow(field));
        continue;
      }
      const group = document.createElement("details"), title = document.createElement("summary");
      group.className = "source-group"; group.open = true; title.textContent = english?field.labelEn:field.labelZh; group.append(title);
      for (const column of field.columns) group.append(fieldRow(column));
      root.append(group);
    }
  };
  let history:string[]=[],future:string[]=[];
  /** 统一记录原生拖拽与平台字段/纸张操作；最多 30 份快照，禁止 replace 重建后清空撤销。 */
  const remember=()=>{
    if(!template)return;
    const value=JSON.stringify(template.getJson());
    if(history[history.length-1]!==value){history.push(value);if(history.length>30)history.shift();future=[]}
  };
  const rebuild=(value:any)=>{
    scope.$("#designer").empty();scope.$("#settings").empty();scope.$("#pagination").empty();
    template=new scope["vue-plugin-hiprint"].hiprint.PrintTemplate({template:value,history:true,settingContainer:"#settings",paginationContainer:"#pagination"});
    bindElementSummary(template);
    template.design("#designer");applyZoom(zoom);
    document.getElementById("designer")!.hidden=false;document.getElementById("preview")!.hidden=true;
  };
  setInterval(remember,500);
  window.addEventListener("message", event => {
    if (event.source !== parent || event.data?.channel !== channel) return;
    const { id, action, payload } = event.data;
    try {
      const library = scope["vue-plugin-hiprint"];
      if(action==="theme"){
        // 仅接受固定语义变量，禁止父消息借主题同步写入任意样式或改变模板内容。
        for(const name of ["--surface","--stage","--text","--muted","--border","--primary","--primary-hover","--primary-active","--danger","--site-font","--content-padding","--section-gap","--control-radius","--control-height","--control-font","--label-font","--control-text","--control-border","--control-disabled","--disabled-text","--control-placeholder","--button-on-primary"]){
          if(typeof payload?.[name]==="string")document.documentElement.style.setProperty(name,payload[name]);
        }
        document.documentElement.style.colorScheme=payload?.dark?"dark":"light";
      } else if (action === "initialize") {
        document.documentElement.lang = payload.language === "en" ? "en" : "zh-CN";
        library.disAutoConnect();
        library.hiprint.init({ providers: [new library.defaultElementTypeProvider()], lang: payload.language });
        // 默认提供器注册在 defaultModule；省略模块名会读取空的 _default，导致元素栏为空。
        library.hiprint.PrintElementTypeManager.build("#elements", "defaultModule");
        organize(payload.language === "en"); filterElements(); sources(payload.contract, payload.language === "en");
        template = new library.hiprint.PrintTemplate({ template: payload.template, history: true,
          settingContainer: "#settings", paginationContainer: "#pagination" });
        bindElementSummary(template);
        template.design("#designer");
        remember();
      } else if (action === "state") {
        remember();
        const panel = template.editingPanel;
        const selected = template.getSelectEls();
        synchronizeTextProperties(selected);
        send({ id, value: { serialized:JSON.stringify(template.getJson()), undo:history.length>1, redo:future.length>0,
          rightWidth:document.querySelector(".side.right")?.getBoundingClientRect().width||360, selectionRevision, selected:selected.length, clipboard:clipboard.length>0, width:panel.width, height:panel.height, pages:template.printPanels.length, zoom } });
        return;
      } else if (action === "workspace") {
        if(payload.action === "toolbarInTitle") {
          // 上移成功后释放画布顶部预留，窗口收窄时由宿主恢复。
          workspaceRoot?.classList.toggle("toolbar-in-title",payload.value === true);
        } else if(payload.action === "quickPanel") {
          const root=document.querySelector(".workspace")!;
          // 快捷面板临时借用属性列，关闭后恢复用户原来的折叠状态。
          root.classList.toggle("quick-panel-active",!!payload.value);
        } else if (["copy","paste","delete"].includes(payload.action)) {
          const panel = template.editingPanel, selected = template.getSelectEls();
          const indices = selected.map((element:any)=>panel.printElements.indexOf(element));
          const current = JSON.parse(JSON.stringify(template.getJson()));
          const target = current.panels[template.printPanels.indexOf(panel)];
          if(payload.action === "copy") clipboard = indices.map((index:number)=>target.printElements[index]);
          else if(payload.action === "delete" && indices.length) {
            remember(); target.printElements = target.printElements.filter((_element:any,index:number)=>!indices.includes(index)); rebuild(current); remember();
          } else if(payload.action === "paste" && clipboard.length) {
            const copies = JSON.parse(JSON.stringify(clipboard));
            copies.forEach((element:any)=>{element.options.left=Number(element.options.left??0)+10;element.options.top=Number(element.options.top??0)+10});
            remember(); target.printElements.push(...copies); rebuild(current); remember();
          }
        } else if(payload.action === "zoom" && Number.isFinite(payload.value)) applyZoom(payload.value);
        else if(payload.action === "fit" && stage) {
          // 按当前画布可用宽度适配纸张，扣除响应式留白，保留引擎缩放范围。
          const style = getComputedStyle(stage);
          const width = stage.clientWidth - parseFloat(style.paddingLeft) - parseFloat(style.paddingRight);
          applyZoom(width / (Number(template.editingPanel.width) * 96 / 25.4));
          stage.scrollLeft = 0;
        }
        else if(payload.action === "align" && ["left","right","top","bottom","vertical","horizontal"].includes(payload.value)) {
          remember(); template.setElsAlign(payload.value); remember();
        } else if(payload.action === "gridSpacing" && Number.isFinite(payload.value) && payload.value>=2 && payload.value<=40) stage!.style.setProperty("--grid-spacing",`${payload.value}pt`);
        else if(payload.action === "grid") stage!.classList.toggle("no-grid", !payload.value);
        else if(payload.action === "ruler") stage!.classList.toggle("no-ruler", !payload.value);
        else throw new Error("PRINT_OPERATION_UNSUPPORTED");
      } else if (action === "snapshot") {
        send({ id, value: JSON.parse(JSON.stringify(template.getJson())) });
        return;
      } else if (action === "replace") {
        remember();rebuild(payload);remember();
      } else if (action === "undo") {
        remember();if(history.length>1){future.push(history.pop()!);rebuild(JSON.parse(history[history.length-1]));}
      } else if (action === "redo") {
        const current=JSON.stringify(template.getJson());
        if(current!==history[history.length-1])remember();
        if(future.length){const value=future.pop()!;history.push(value);rebuild(JSON.parse(value));}
      } else if (action === "preview") {
        const target = document.getElementById("preview")!;
        scope.$(target).empty().append(template.getHtml(payload));
        document.getElementById("designer")!.hidden = true;
        target.hidden = false;
      } else if (action === "design") {
        document.getElementById("designer")!.hidden = false;
        document.getElementById("preview")!.hidden = true;
      } else throw new Error("PRINT_OPERATION_UNSUPPORTED");
      send({ id, value: null });
    } catch {
      // 不跨边界传递上游异常正文，防止模板数据或内部路径进入主应用日志。
      send({ id, error: "PRINT_ENGINE_FAILURE" });
    }
  });
  const script = document.createElement("script");
  script.addEventListener("load", () => send({ ready: true }));
  script.addEventListener("error", () => send({ error: "PRINT_ENGINE_LOAD_FAILED" }));
  script.src = document.documentElement.dataset.engine!;
  document.body.append(script);
}
