import {describe,expect,it} from 'vitest';
import type {Descriptor,Binding,EncoderRow} from './index';
import {capabilityDirectory,instanceReferences} from './capabilityDirectory';

/** 隔离声明验证目录索引，测试数据只在当前用例中可见。 */
function sample(owner:string,version:number):Descriptor{
  return {objectType:owner,version:1,codingFields:[{field:'number',operationCode:'issue',maxLength:20}],
    operations:[{operationCode:'issue',operationId:owner+'.issue',interaction:{version:2,
      capabilities:['WORKFLOW','PRINT','MESSAGE','BUSINESS'].map(service=>({service,reference:'shared',
        dataContract:'source',dataVersion:version,completion:'CALLBACK'}))}}]} as unknown as Descriptor;
}
describe('能力目录可见性与版本',()=>{
  it('同名不同服务和数据版本分开，未接通的驱动不生成可用入口',()=>{
    const rows=capabilityDirectory([sample('A',1),sample('B',1),sample('C',2)]);
    expect(rows.filter(r=>r.key===rows[0].key).map(r=>r.owner)).toEqual(['A','B']);
    expect(rows.some(r=>r.service==='MESSAGE'||r.service==='BUSINESS')).toBe(false);
    expect(new Set(rows.filter(r=>r.service==='CODING').map(r=>r.key)).size).toBe(3);
  });
  it('只读探测同版编码和同操作打印回执，缺少探测时保持未知',()=>{
    const rows=capabilityDirectory([sample('A',1)]);
    const binding={id:'b',operationCode:'issue',service:'PRINT',sceneCode:'scene'} as Binding;
    const encoder={encoderKey:'n',field:'number',enabled:true,ruleKey:'seq',ruleVersion:3} as EncoderRow;
    expect(instanceReferences(rows[2],[],[encoder],[],[],[{ruleKey:'seq',ruleVersion:4}])[0].available).toBe(false);
    const scenes=[{code:'scene',name:'Preview'}];
    expect(instanceReferences(rows[1],[binding],[],[],scenes,[],[])[0].online).toBeUndefined();
    expect(instanceReferences(rows[1],[binding],[],[],scenes,[],[
      {code:'RENDERER_ONLINE',operationCode:'issue',target:'scene',ready:false}
    ])[0]).toMatchObject({available:true,online:false});
  });
  it('旧流程引用不自动替换为新版本，停用编码器继续显示原规则版本',()=>{
    const rows=capabilityDirectory([sample('A',1)]);
    const binding={id:'b',operationCode:'issue',service:'WORKFLOW',definitionId:'f',definitionVersion:1} as Binding;
    expect(instanceReferences(rows[0],[binding],[],[{id:'f',name:'next',version:2}],[]))
      .toEqual([{id:'b',reference:'f @1',available:false,enabled:undefined}]);
    const encoder={encoderKey:'n',field:'number',enabled:false,ruleKey:'seq',ruleVersion:3} as EncoderRow;
    expect(instanceReferences(rows[2],[],[encoder],[],[])[0]).toMatchObject({enabled:false,reference:'seq @3'});
  });
});