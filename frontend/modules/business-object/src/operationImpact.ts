import type {OperationPlans} from './index';

/**
 * 仅使用当前授权对象的服务端快照与有限运行记录，禁止将草稿或同名旧版本视作执行证据。
 * @param sourceVersion 当前来源对象声明版本
 * @param data 已授权的计划与最近运行元数据；缺省时不构造依赖
 * @returns 所有可见分支的版本影响及对应运行，不推断不可见目标的名称
 */
export function operationImpact(sourceVersion:number,data?:OperationPlans){
  if(!data?.supported)return [];
  return data.plans.flatMap(({snapshot:plan})=>plan.branches.map(branch=>{
    const target=data.targets.find(item=>item.type===branch.target);
    const runs=target?data.runs.filter(run=>run.sourceOp===plan.trigger&&run.revision===plan.revision&&
      run.branchKey===branch.slot&&run.targetType===target.type&&run.targetOp===branch.action):[];
    const status=!plan.enabled?'disabled':!target?'unavailable':
      sourceVersion!==plan.sourceVersion||target.version!==branch.targetVersion?'versionChanged':
      !target.actions.includes(branch.action)?'actionChanged':'compatible';
    return {trigger:plan.trigger,revision:plan.revision,slot:branch.slot,stage:branch.stage,
      target:target?target.type+'.'+branch.action:'—',targetVersion:target?branch.targetVersion:'—',
      currentVersion:target?.version??'—',status,latest:runs[0],count:runs.length};
  }));
}
