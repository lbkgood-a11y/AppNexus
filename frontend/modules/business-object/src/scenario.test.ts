import { describe, expect, it } from 'vitest';
import { bindingMatches, graph, matching, type Journey } from './scenario';
import type { ActionBranch, Binding, Descriptor } from './index';

/** 值均来自测试样本；无 HTTP 调用，不写入租户配置。 */
const make=(op:string,value:string,field='capacity'):ActionBranch=>({
  slot:'a',action:'create',operator:op,expected:value,field,stage:1,compensate:false,
  target:'StorageArea',targetVersion:2,mapping:{},codeSuffix:'',nameSuffix:''
});
describe('场景推演边界',()=>{
  it('第三个隔离目标沿用提供方名称及字段，节点不重叠且保留原分支索引',()=>{
    const branches=['First','Second','Isolated'].map((target,i)=>({...make('ALWAYS','',''),
      action:'queueReview',slot:'slot'+i,target,mapping:{ticket:'externalNo'}}));
    const j={descriptor:{fields:[],operations:[]},modes:['arrival','parallel'],preparation:true,
      branches,nodeNames:{Isolated:'隔离目标'},name:'测试',arrival:'ON'} as unknown as Journey;
    for(const layer of ['business','downstream'] as const){
      const {nodes}=graph(j,layer,key=>key);
      const targets=nodes.filter(n=>n.index!==undefined);
      expect(new Set(targets.map(n=>n.col+','+n.row)).size).toBe(3);
      expect(targets.find(n=>n.index===2)).toMatchObject({label:'隔离目标',hint:'externalNo → ticket'});
    }
  });
  it('到场模板同时命中两类待办，未命中不生成相应任务',()=>{
    const quality={...make('EQ','SAMPLED','qualityStrategy'),slot:'quality',action:'prepare',target:'BulkInboundQualityOrder',mapping:{reference:'taskNo'}};
    const meter={...make('STARTS_WITH','S','templateCode'),slot:'meter',action:'prepare',target:'BulkInboundMeteringOrder',mapping:{reference:'templateCode'}};
    const items=[quality,meter];
    expect(matching(items,{qualityStrategy:'SAMPLED',templateCode:'STUDIO'})).toEqual(items);
    expect(matching(items,{qualityStrategy:'SAMPLED',templateCode:'OTHER'})).toEqual([quality]);
    expect(matching(items,{qualityStrategy:'OTHER',templateCode:'OTHER'})).toEqual([]);
  });
  it('大数及六位小数按吨精确比较，零命中才选择默认分支',()=>{
    const first=make('GE','9007199254740993.000001'),fallback=make('ELSE','','');
    expect(matching([first,fallback],{capacity:'9007199254740993.000000'})).toEqual([fallback]);
    expect(matching([first,fallback],{capacity:'9007199254740993.000001'})).toEqual([first]);
    expect(matching([first,fallback],{capacity:''})).toEqual([fallback]);
    expect(()=>matching([first],{capacity:'-1'})).toThrow();
  });
  it('全部命中的分支可以一起执行',()=>{
    const a=make('STARTS_WITH','P','code'),b=make('EQ','true','enabled');
    expect(matching([a,b,make('ELSE','','')],{code:'P01',enabled:'true'})).toEqual([a,b]);
  });
  it('绑定缺失字段不放行，负数按十进制比较',()=>{
    const d={fields:[{key:'n',type:'NUMBER'}]} as Descriptor;
    const b={conditions:[{field:'n',operator:'LT',value:'-0.02'}]} as Binding;
    expect(bindingMatches(d,b,{})).toBe(false);
    expect(bindingMatches(d,b,{n:'-0.021'})).toBe(true);
    expect(bindingMatches(d,b,{n:'-0.0200'})).toBe(false);
  });
  it('没有声明的流程和到场能力不能出现在画布',()=>{
    const j={descriptor:{fields:[],operations:[]},modes:[],name:'test'} as unknown as Journey;
    const model=graph(j,'business',key=>key);
    expect(model.nodes.map(n=>n.id)).toEqual(['root','security','ops']);
  });
  it('两级并行显示两个汇聚点，所有连线都有真实端点',()=>{
    const branches=[make('ALWAYS',''),make('ALWAYS',''),{...make('ALWAYS',''),stage:2}];
    const model=graph({descriptor:{operations:[]},modes:['parallel'],branches} as unknown as Journey,'downstream',key=>key);
    const ids=model.nodes.map(n=>n.id);
    expect(ids).toContain('join2');
    expect(model.edges.every(e=>ids.includes(e.from)&&ids.includes(e.to))).toBe(true);
    expect(model.edges.filter(e=>e.to==='join1')).toHaveLength(2);
  });
});
