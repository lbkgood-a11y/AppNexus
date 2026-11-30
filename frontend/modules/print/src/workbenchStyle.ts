/**
 * 设计器工作区排版；仅控制外壳和原生属性控件的排版，不覆盖纸张尺寸、坐标或 transform。
 * 左栏默认 232px、右栏 360px；折叠资源栏保留 48px 图标轨道，窄屏优先释放画布宽度。
 */
export const workbenchStyle = `
.workspace{grid-template-columns:var(--resources-width,232px) minmax(0,1fr) var(--properties-width,360px)}
.side{grid-row:1;padding:var(--content-padding,8px)}
.left{grid-column:1}.right{grid-column:3}
/* 面板名称供辅助技术识别，页签与折叠按钮共用一条可见栏。 */
.side h2{position:absolute;width:1px;height:1px;padding:0;margin:0;overflow:hidden;clip-path:inset(50%);white-space:nowrap}
.resource-tabs{
  position:sticky;top:calc(-1 * var(--content-padding,8px));z-index:2;background:var(--surface);
  margin:calc(-1 * var(--content-padding,8px)) calc(-1 * var(--content-padding,8px)) var(--section-gap,8px);
  min-height:44px;flex-wrap:nowrap;
}
.left .resource-tabs{padding-left:36px}.right .resource-tabs{padding-right:36px}
.resource-tabs button{font-size:13px;padding:8px 4px;border-bottom:2px solid transparent}
.resource-tabs button[aria-pressed="true"]{color:var(--primary);border-bottom-color:var(--primary);font-weight:600}
#element-search{min-height:34px;margin-bottom:var(--section-gap,8px);border-radius:var(--control-radius,4px)}
#element-search-empty,#selection-hint{margin:0;padding:8px;background:var(--stage);border-radius:var(--control-radius,4px)}
#resource-settings:has(#settings .hiprint-option-item) #selection-hint{display:none}
#resource-sources>.capability-note{margin:0 0 var(--section-gap,8px)}
#resource-sources>.source-field,.source-group{border-bottom:1px solid var(--border)}
.source-group{margin:0 0 var(--section-gap,8px);padding:4px 0}
.source-group summary{padding:4px 8px}
.source-field{color:var(--text);line-height:1.4}
.source-field small{display:block;margin-top:3px;color:var(--muted);font-size:12px}
#elements section{margin:0 0 var(--section-gap,8px)}#elements .title{font-size:12px;color:var(--text);margin:0 0 6px;font-weight:600}
#elements ul{grid-template-columns:repeat(2,minmax(0,1fr));gap:6px}#elements .ep-draggable-item{border:1px solid var(--border);min-height:34px;padding:7px 6px;font-size:13px;border-radius:var(--control-radius,4px);white-space:normal;overflow-wrap:anywhere}
#elements .ep-draggable-item:hover,#elements .ep-draggable-item:focus-visible{background:var(--stage);border-color:var(--primary)}#elements .ep-draggable-item svg{width:16px;height:16px}
.capability-note{font-size:12px;line-height:1.6}.stage{grid-column:2;grid-row:1;padding:32px;background-image:none}/* 网格仅用于设计态纸张，间隔 10pt；background 不占布局，不参与 pt/mm 坐标计算。 */
.stage:not(.no-grid) #designer .hiprint-printPaper.design{background-image:linear-gradient(to right,rgba(128,128,128,.08) 1px,transparent 1px),linear-gradient(to bottom,rgba(128,128,128,.08) 1px,transparent 1px);background-size:var(--grid-spacing,10pt) var(--grid-spacing,10pt)}
.stage.no-grid #designer .hiprint-printPaper.design{background-image:none}
/* HiPrint 以内联样式给选区和手柄着色，只覆盖设计态颜色，保留命中区和拖拽行为。 */
#designer .resize-panel.selected{background-color:color-mix(in srgb,var(--primary) 10%,transparent)!important;outline:1px solid var(--primary)}
#designer .resize-panel.selected .resizebtn{background-color:var(--primary)!important;box-shadow:0 0 0 1px var(--surface)}
#designer .resize-panel.selected .size-box{background-color:var(--primary)}
.hiprint_rul_wrapper{opacity:.5}.hiprint_rul_wrapper:hover{opacity:1}
.side .hiprint-option-item-row{padding-bottom:0;margin-bottom:8px;border:0}.side .hiprint-option-item-label{font-size:12px;padding-bottom:4px}
.side input,.side select{min-height:28px;font-size:13px}.prop-tab-items{flex-wrap:wrap;gap:4px}.prop-tab-item{padding:6px;font-size:12px}
/* 上游属性页是可换行的 flex 容器，分组与操作栏须独占整行，避免与原生半宽字段混排。 */
#settings .property-section,#settings .property-actions{flex:0 0 100%;min-width:0;max-width:100%}
#element-selection{display:grid;gap:2px;padding:8px;margin-bottom:var(--section-gap,8px);border-bottom:1px solid var(--border)}
.element-selection-type{font-size:var(--control-font,14px);color:var(--text);line-height:1.5}
.element-selection-id{font-size:var(--label-font,13px);color:var(--muted);overflow-wrap:anywhere;font-variant-numeric:tabular-nums}
.property-section{margin:0 0 var(--section-gap,8px);border:1px solid var(--border);border-radius:var(--control-radius,4px)}
.property-section>summary{cursor:pointer;font-size:var(--control-font,14px);line-height:1.5;font-weight:600;padding:8px;background:var(--stage);color:var(--text)}
.property-fields{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:8px;padding:8px;align-items:end}
#settings .property-fields>.hiprint-option-item{width:100%;min-width:0;padding:0;margin:0}
.property-fields>.hiprint-option-item-row,.property-fields>.hiprint-option-item:only-child{grid-column:1/-1}
/* 属性编辑器使用宿主表单字号、控件高度和语义色。仅命中编辑区，避免改变印刷内容。 */
#settings{font:var(--control-font,14px)/1.5 var(--site-font);color:var(--text);accent-color:var(--primary)}
#settings .prop-tab-item{font:inherit;color:var(--muted);background:var(--surface);border-color:transparent}
#settings .prop-tab-item:is(.active,.selected){color:var(--primary);border-color:var(--primary)}
#settings .hiprint-option-item-label{font-size:var(--label-font,13px);line-height:1.5;color:var(--muted);margin:0 0 4px;padding:0;overflow-wrap:anywhere}
#settings .hiprint-option-item-field{min-width:0;max-width:100%}
#settings .hiprint-option-item-field :is(input:not([type=hidden],[type=checkbox],[type=radio],[type=range]),select,textarea){
  min-width:0;max-width:100%;min-height:var(--control-height,32px);padding:4px 8px;
  font:inherit;color:var(--control-text,var(--text))!important;border-radius:var(--control-radius,4px);
  border-color:var(--control-border,var(--border))!important;
}
#settings .hiprint-option-item-field textarea{min-height:calc(2 * var(--control-height,32px));resize:vertical}
#settings .hiprint-option-item-field :is(input,textarea)::placeholder{color:var(--control-placeholder,var(--muted))}
#settings .hiprint-option-item-field :is(input,textarea,select):focus-visible{outline:1px solid var(--primary);outline-offset:0;border-color:var(--primary)!important}
#settings .hiprint-option-item-field :is(input,textarea,select):disabled{background:var(--control-disabled,var(--stage))!important;color:var(--disabled-text,var(--muted))!important}
.property-actions{display:flex;flex-wrap:wrap;justify-content:flex-end;align-items:center;gap:8px;border-top:1px solid var(--border);padding-top:8px}
#settings .property-actions>.hiprint-option-item-settingBtn{
  height:var(--control-height,32px);margin:0;padding:0 12px;font:inherit;cursor:pointer
}
#settings .property-actions>.hiprint-option-item-submitBtn{color:var(--button-on-primary,#fff)!important;padding:0 12px}
#settings .property-actions>.hiprint-option-item-deleteBtn{background:var(--surface);color:var(--danger);border-color:var(--control-border,var(--border));border-radius:var(--control-radius,4px)}
.right{container-type:inline-size}
#settings .prop-tabs .property-section{border:0}
#settings .prop-tabs .property-section>summary{border-radius:var(--control-radius,4px)}
#settings .prop-tabs .property-fields{padding:8px 4px}
/* 组合按钮沿用宿主表单尺寸和状态色；颜色字段保留 HiPrint 的取色器与实际值。 */
.property-fields>.property-enhanced{grid-column:1/-1}
.property-control-buttons{display:flex;align-items:center;flex-wrap:wrap;gap:4px}
.property-control-buttons>button{
  display:inline-grid;place-items:center;flex:none;width:var(--control-height,32px);height:var(--control-height,32px);
  padding:0;border:1px solid var(--control-border,var(--border));border-radius:var(--control-radius,4px);
  background:var(--surface);color:var(--control-text,var(--text));cursor:pointer
}
.property-control-buttons>button>svg{width:16px;height:16px;fill:currentColor}
.property-control-buttons>button[aria-pressed="true"]{color:var(--primary);border-color:var(--primary);background:color-mix(in srgb,var(--primary) 12%,var(--surface))}
.property-control-buttons>button:enabled:hover{color:var(--primary);border-color:var(--primary)}
.property-control-buttons>button:disabled{cursor:not-allowed;color:var(--disabled-text,var(--muted));background:var(--control-disabled,var(--stage))}
.property-control-buttons>select{flex:1;min-width:0}
.property-size-stepper{flex-wrap:nowrap}
#settings .property-color .minicolors{display:block;width:100%}
#settings .property-color .hiprint-option-item-field .minicolors-input{width:100%;padding-inline-start:34px}
#settings .property-color .minicolors>.minicolors-swatch{
  top:calc((var(--control-height,32px) - 18px)/2);left:8px;width:18px;height:18px;
  border:1px solid var(--control-border,var(--border));border-radius:var(--control-radius,4px)
}
/* 仅在宽栏排列元素的单控件属性。原生表格、组合值及纸张属性保留各自的列宽。 */
@container (min-width:320px){
  #settings .prop-tabs .property-fields>.hiprint-option-item:is(.property-enhanced,:has(> .hiprint-option-item-field > :is(select,textarea,input:is([type=text],[type=number])):only-child)){
    grid-column:1/-1;display:grid;grid-template-columns:minmax(0,29%) minmax(0,1fr);align-items:center;gap:12px
  }
  #settings .prop-tabs .property-fields>.hiprint-option-item:is(.property-enhanced,:has(> .hiprint-option-item-field > :is(select,textarea,input:is([type=text],[type=number])):only-child))>.hiprint-option-item-label{
    margin:0;color:var(--control-text,var(--text))
  }
}
@container (max-width:270px){.property-fields{grid-template-columns:minmax(0,1fr)}}
.workspace.left-collapsed{grid-template-columns:48px minmax(0,1fr) var(--properties-width,360px)}.workspace.right-collapsed{grid-template-columns:var(--resources-width,232px) minmax(0,1fr) 0}.workspace.left-collapsed.right-collapsed{grid-template-columns:48px minmax(0,1fr) 0}
.left-collapsed .left{visibility:visible;padding:48px 4px 8px;overflow:auto}.left-collapsed .left h2,.left-collapsed .left .resource-tabs,.left-collapsed #element-search,.left-collapsed .left .capability-note,.left-collapsed #elements .title,.left-collapsed #resource-sources{display:none!important}.left-collapsed #resource-elements{display:block!important}.left-collapsed #elements ul{grid-template-columns:1fr}.left-collapsed #elements .ep-draggable-item{font-size:0;justify-content:center}.left-collapsed #elements .ep-draggable-item svg{margin:0}
@media(min-width:701px){
  .workspace.right-collapsed.quick-panel-active{grid-template-columns:var(--resources-width,232px) minmax(0,1fr) var(--properties-width,360px)}
  .workspace.left-collapsed.right-collapsed.quick-panel-active{grid-template-columns:48px minmax(0,1fr) var(--properties-width,360px)}
}
.quick-panel-active .toggle-right,.quick-panel-active .resize-right{display:none}.quick-panel-active .right{visibility:hidden}
.panel-resize{position:absolute;top:44px;bottom:0;width:6px;cursor:col-resize;z-index:4;touch-action:none}.resize-left{left:calc(var(--resources-width,232px) - 3px)}.resize-right{right:calc(var(--properties-width,360px) - 3px)}.panel-resize:hover,.panel-resize:focus-visible{background:var(--primary);opacity:.35}.left-collapsed .resize-left,.right-collapsed .resize-right{display:none}
@media(max-width:1100px){.workspace{--resources-width:200px;--properties-width:320px}.stage{padding:28px}}
/* 手机保留左侧图标轨道和纸张滚动区，展开的原生面板覆盖画布，避免将画布挤成零宽。 */
@media(max-width:700px){
  .workspace,.workspace.left-collapsed,.workspace.right-collapsed,.workspace.left-collapsed.right-collapsed{
    width:100%;grid-template-columns:48px minmax(0,1fr) 0
  }
  .stage{padding:44px 16px 16px}
  .workspace:not(.left-collapsed) .left,.workspace:not(.right-collapsed) .right{
    position:absolute;grid-area:auto;top:0;bottom:0;z-index:4
  }
  .workspace:not(.left-collapsed) .left{left:0;width:min(240px,calc(100% - 48px))}
  .workspace:not(.right-collapsed) .right{right:0;width:min(320px,calc(100% - 48px))}
  .panel-resize{display:none}
}
/* 嵌入工具栏只增加设计态滚动区的顶部留白，纸张尺寸、标尺和预览不参与。 */
.workspace.toolbar-docked:not(.toolbar-in-title):has(#designer:not([hidden])) .stage{padding-top:60px}
.workspace:has(#preview:not([hidden])){grid-template-columns:0 minmax(0,1fr) 0}
.workspace:has(#preview:not([hidden])) .side,
.workspace:has(#preview:not([hidden])) .panel-toggle,
.workspace:has(#preview:not([hidden])) .panel-resize{visibility:hidden}
/* 预览仅展示引擎生成内容，防御性排除所有设计辅助元素。 */
#preview .hiprint_rul_wrapper,#preview .verLine,#preview .horLine,#preview .toplineOfPosition,#preview .leftlineOfPosition,#preview .rightlineOfPosition,#preview .bottomlineOfPosition,#preview .resize-panel{display:none!important}
#preview .hiprint-printPaper{background:#fff!important;background-image:none!important}
.hiprint-printPaper{box-shadow:0 2px 10px #00000012}
`;
