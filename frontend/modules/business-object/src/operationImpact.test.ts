import {describe,it,expect} from 'vitest';
import {operationImpact} from './operationImpact';
import type {OperationPlans} from './index';

/** 同一槽位可能被不同版本复用，不能沿用旧事件成功记录。 */
function fixture(){
  const run={sourceOp:'change',revision:3,branchKey:'next',targetType:'Target',targetOp:'update',resultCode:'FAILED'};
  return {supported:true,targets:[{type:'Target',version:2,actions:['update']}],
    plans:[{snapshot:{enabled:true,sourceVersion:1,revision:3,trigger:'change',branches:[
      {target:'Target',targetVersion:2,slot:'next',action:'update',stage:1}]}}],
    runs:[{...run,revision:2,resultCode:'SUCCESS'},{...run,targetOp:'create'},run]} as unknown as OperationPlans;
}
describe('编排依赖影响',()=>{
  it('版本匹配不掩盖当前失败，忽略同名旧版本与其他操作',()=>{
    expect(operationImpact(1,fixture())[0]).toMatchObject({status:'compatible',count:1,latest:{resultCode:'FAILED'}});
  });
  it('目标不可见时不回显旧标识、历史事件或版本',()=>{
    const data=fixture();
    data.targets=[];
    expect(operationImpact(1,data)[0]).toMatchObject({status:'unavailable',target:'—',count:0,targetVersion:'—'});
  });
  it('识别来源及目标版本变化和执行器撤除',()=>{
    const data=fixture();
    expect(operationImpact(2,data)[0].status).toBe('versionChanged');
    data.targets[0].version=3;
    expect(operationImpact(1,data)[0].status).toBe('versionChanged');
    data.targets[0].version=2;data.targets[0].actions=[];
    expect(operationImpact(1,data)[0].status).toBe('actionChanged');
  });
});