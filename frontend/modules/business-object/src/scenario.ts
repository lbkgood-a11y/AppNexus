import type { PlatformIconName } from '@appnexus/icons';
import type { ActionBranch, Binding, Descriptor, ObjectRelation } from './index';
import { declaredOutcomes } from './declaredOutcomes';

/** 关系节点只指向已有编辑区，坐标、显示名均不能决定操作权限。 */
export interface RelationNode {
  id:string; scene:string; label:string; hint:string; icon:PlatformIconName; col:number; row:number;
  index?:number; warn?:boolean;
}
/** 虚线表示引用，不表示自动执行。 */
export interface RelationEdge {from:string;to:string;label:string;reference:boolean}
/** 编辑器提供只读视图，禁止把设计提案作为真实规则参与预演。 */
export interface Journey {
  descriptor:Descriptor; name:string; modes:string[]; bindings:Binding[]; flowLabel:string;
  arrival:string; arrivalField:string; target:string; branches:ActionBranch[]; trigger:string;
  /** 来自已授权的目标目录，不根据目标编码推断分支类别。 */
  relations?:ObjectRelation[];
  prerequisites?:Record<string,string>;
  nodeNames?:Record<string,string>;preparation?:boolean;
  synchronous:string; invalid:string; zh:boolean;
  creationValid:boolean; creationMapping:Record<string,string>;codeSuffix:string;nameSuffix:string;
}
export type Layer='business'|'resources'|'downstream';
type Translator=(key:string)=>string;

/** 由当前契约、配置和未发布草稿派生关系，不提供任意连线或流程节点编辑。 */
export function graph(j:Journey,layer:Layer,tr:Translator){
  const nodes:RelationNode[]=[],edges:RelationEdge[]=[];
  function add(id:string,scene:string,label:string,hint:string,icon:PlatformIconName,col:number,row:number,warn=false,index?:number){
    nodes.push({id,scene,label,hint,icon,col,row,warn,index});
  }
  function link(from:string,to:string,label='',reference=false){edges.push({from,to,label,reference});}
  const d=j.descriptor,flows=declaredOutcomes(d);
  const states=flows.filter(o=>o.state!=='—');
  const bind=j.modes.find(m=>m==='workflow'||m==='binding');
  const arrival=j.modes.includes('arrival');
  const preparation=j.preparation??arrival;
  const targetLabel=(b:ActionBranch)=>j.nodeNames?.[b.target]??b.target;
  const mappingLabel=(b:ActionBranch)=>Object.entries(b.mapping).map(([key,value])=>value+' → '+key).join(', ');
  const root=(row=1)=>add('root','fields',j.name,tr('fields')+' · '+d.fields.length,'document',2,row);
  if(layer==='resources'){
    root();
    const groups=new Map<string,number>();
    for(const f of d.fields){
      const key=f.key.includes('.')?f.key.split('.')[0]:'root';
      groups.set(key,(groups.get(key)??0)+1);
    }
    const resources=[...(d.dataAccess?.resources??[]),...(d.dataAccess?.otherDomain?.resources??[])];
    const list:{name:string;hint:string;scene:string;icon:PlatformIconName}[]=[...groups].map(([key,n])=>({name:key==='root'?tr('main'):['lines','driver'].includes(key)?tr(key):key,
      hint:tr('fields')+' · '+n,scene:'fields',icon:'sampleData' as const}));
    resources.forEach(item=>list.push({name:j.zh?item.nameZh:item.nameEn,hint:item.resource,scene:'access',icon:'shield'}));
    list.forEach((item,i)=>{
      add('resource'+i,item.scene,item.name,item.hint,item.icon,i%3+1,2+Math.floor(i/3));
      link('root','resource'+i,'',true);
    });
    // 与资源节点分行，反向关系保持真实箭头方向，不将引用画成可执行指令。
    (j.relations??[]).forEach((relation,index)=>{
      const outgoing=relation.direction==='OUT',id='relation'+index;
      add(id,'relations',outgoing?relation.target:relation.source,relation.definition.keySource,'link',
        index%3+1,2+Math.ceil(list.length/3)+Math.floor(index/3));
      link(outgoing?'root':id,outgoing?id:'root',relation.definition.cardinality,true);
    });
    return {nodes,edges};
  }
  if(layer==='downstream'&&j.modes.includes('parallel')){
    add('root','parallel',arrival?tr('task'):j.name,tr(j.trigger),'document',2,1);
    let prev='root',row=2;
    const stages=[...new Set(j.branches.map(b=>b.stage))].sort((a,b)=>a-b);
    for(const stage of stages){
      const list=j.branches.map((b,i)=>({b,i})).filter(x=>x.b.stage===stage);
      for(const [n,{b,i}] of list.entries()){
        const col=list.length===1?2:list.length===2?1+n*2:n%3+1;
        add('branch'+i,'parallel',preparation?targetLabel(b):b.slot||tr('branch'),preparation?mappingLabel(b): (b.target||'—')+' · '+tr(b.action||'create'),
          'branch',col,row+Math.floor(n/3),!b.target,i);
        link(prev,'branch'+i,n===0?tr('level')+' '+stage:'');
      }
      row+=Math.ceil(list.length/3);
      add('join'+stage,'parallel',tr('join'),tr('level')+' '+stage,'merge',2,row++);
      for(const {i} of list)link('branch'+i,'join'+stage);
      prev='join'+stage;
    }
    if(!stages.length){add('setup','parallel',tr('branch'),tr('startBranch'),'add',2,2);link('root','setup');}
    return {nodes,edges};
  }
  root();
  if(layer==='business'){
    if(d.codingFields?.length){
      const key=d.codingFields[0].field;
      const f=d.fields.find(item=>item.key===key);
      add('code','coding',tr('coding'),f?(j.zh?f.nameZh:f.nameEn):key,'edit',1,1);
      link('code','root','',true);
    }
    add('security','access',tr('access'),tr('policy'),'shield',3,1);link('security','root','',true);
  }
  let previous='root',level=2;
  if(bind){
    add('flow',bind,tr(bind),j.flowLabel||tr('unbound'),'workflow',2,level++,!j.bindings.length);
    link('root','flow',tr('submit'));previous='flow';
    states.forEach((state,index)=>{
      const canContinue=j.prerequisites?.[state.operation]===state.result;
      const id='outcome'+index;
      add(id,'lifecycle',state.state,state.operation,canContinue?'check':'document',2+index%2,level+Math.floor(index/2));
      link('flow',id,state.result);
    });
    level+=Math.ceil(states.length/2);
  }
  if(arrival){
    add('arrival','arrival',tr('arrival'),tr(j.arrival),'user',2,level);
    add('task','arrival',tr('task'),tr('sourceId'),'briefcase',3,level);
    const origins=states.map((state,index)=>({state,index})).filter(({state})=>j.prerequisites?.[state.operation]===state.result);
    if(origins.length)origins.forEach(({index})=>link('outcome'+index,'arrival',tr('onsite')));
    else if(!states.length)link(previous,'arrival',tr('onsite'));
    link('arrival','task','',j.arrival==='OFF');
    if(preparation)j.branches.forEach((b,i)=>{
      add('pending'+i,'parallel',targetLabel(b),mappingLabel(b),'briefcase',2+i%2,level+1+Math.floor(i/2),false,i);
      link('task','pending'+i,b.operator==='ALWAYS'?tr('prepare'):b.operator);
    });
  }else if(j.modes.includes('creation')){
    add('creation','creation',tr('creation'),j.synchronous||tr('chooseTarget'),'link',1,level);
    add('parallel','parallel',tr('parallel'),tr('branches')+' · '+j.branches.length,'branch',3,level);
    link(previous,'creation',tr('sync'));link(previous,'parallel',tr('async'));
  }else if(!bind){
    add('ops','operations',tr('operations'),String(d.operations.length),'settings',2,2);link('root','ops','',true);
  }
  return {nodes,edges};
}

/** 吨位按六位小数精确比较，避免 JavaScript 浮点在边界值上与服务端不一致。 */
function tonnes(value:string){
  if(!/^[0-9]{1,18}([.][0-9]{1,6})?$/.test(value))throw new Error('invalid');
  const [whole,part='']=value.split('.');
  return BigInt(whole+part.padEnd(6,'0'));
}
/** 分级匹配与服务端 BranchConditions 一致，无任何网络或业务副作用。 */
export function matching(branches:ActionBranch[],values:Record<string,string>){
  const hit=branches.filter(b=>{
    if(b.operator==='ALWAYS')return true;
    if(b.operator==='ELSE')return false;
    const value=values[b.field];
    if(!value?.trim())return false;
    if(b.operator==='STARTS_WITH')return value.startsWith(b.expected);
    const [a,z]=b.field==='capacity'?[tonnes(value),tonnes(b.expected)]:[value,b.expected];
    switch(b.operator){
      case 'EQ':return a===z;
      case 'NE':return a!==z;
      case 'LT':return a<z;
      case 'LE':return a<=z;
      case 'GT':return a>z;
      case 'GE':return a>=z;
      default:throw new Error('invalid');
    }
  });
  return hit.length?hit:branches.filter(b=>b.operator==='ELSE');
}

/** 本地预演只比较用户输入的示例，数值用有符号十进制字符串对齐，拒绝不支持的格式。 */
export function bindingMatches(d:Descriptor,b:Binding,values:Record<string,string>){
  return b.conditions.every(c=>{
    const field=d.fields.find(f=>f.key===c.field);
    const source=values[c.field];
    if(!field||source==null||source==='')return false;
    let left:string|bigint=source,right:string|bigint=c.value;
    if(field.type==='NUMBER'){
      if(![source,c.value].every(s=>/^-?\d+(\.\d+)?$/.test(s)))throw new Error('number');
      const fraction=(s:string)=>s.split('.')[1]??'';
      const n=Math.max(fraction(source).length,fraction(c.value).length);
      const decimal=(s:string)=>BigInt(s.split('.')[0]+fraction(s).padEnd(n,'0'));
      left=decimal(source);right=decimal(c.value);
    }
    return ({EQ:left===right,NE:left!==right,GT:left>right,GE:left>=right,LT:left<right,LE:left<=right} as Record<string,boolean>)[c.operator]??false;
  });
}
