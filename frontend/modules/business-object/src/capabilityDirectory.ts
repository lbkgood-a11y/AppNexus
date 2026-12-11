import type {Binding,Descriptor,EncoderRow} from './index';

/** 只使用当前授权目录，禁止以引用编码跨租户查询或从声明推断运行健康。 */
export function capabilityDirectory(objects:Descriptor[]){
  return objects.flatMap(d=>{
    const rows=d.operations.flatMap(op=>op.interaction.capabilities
      .filter(c=>['WORKFLOW','PRINT'].includes(c.service))
      .map(c=>({owner:d.objectType,ownerVersion:d.version,operation:op.operationId,code:op.operationCode,
        service:c.service,contract:c.reference,version:op.interaction.version,completion:c.completion,
        field:'',key:JSON.stringify([c.service,c.reference,op.interaction.version,c.dataContract??'',c.dataVersion??null])})));
    for(const field of d.codingFields??[]){
      const op=d.operations.find(o=>o.operationCode===field.operationCode);
      if(op)rows.push({owner:d.objectType,ownerVersion:d.version,operation:op.operationId,code:op.operationCode,
        service:'CODING',contract:field.field,version:op.interaction.version,completion:'',field:field.field,
        key:JSON.stringify(['CODING',d.objectType,field.field])});
    }
    return rows;
  });
}

/** 当前编辑版本的专业实例引用。空集合不等同于服务不可用，编码器的停用状态单独标记。 */
export function instanceReferences(row:ReturnType<typeof capabilityDirectory>[number],bindings:Binding[],
  encoders:EncoderRow[],flows:{id:string;version:number;name:string}[],scenes:{code:string;name:string}[],
  rules?:{ruleKey:string;ruleVersion:number}[],checks?:{operationCode:string;code:string;target:string;ready:boolean}[]){
  if(row.service==='CODING')return encoders.filter(e=>e.field===row.field).map(e=>({
    id:e.encoderKey,reference:e.ruleKey+' @'+e.ruleVersion,enabled:e.enabled,available:rules?.some(r=>r.ruleKey===e.ruleKey&&r.ruleVersion===e.ruleVersion),
    online:undefined}));
  return bindings.filter(b=>b.operationCode===row.code&&b.service===row.service).map(b=>{
    const flow=flows.find(f=>f.id===b.definitionId&&f.version===b.definitionVersion);
    const scene=scenes.find(s=>s.code===b.sceneCode);
    const online=row.service==='PRINT'?checks?.find(item=>item.operationCode===row.code&&
      item.code==='RENDERER_ONLINE'&&item.target===b.sceneCode)?.ready:undefined;
    return {id:b.id,online,reference:row.service==='WORKFLOW'?(flow?.name??b.definitionId??'—')+' @'+b.definitionVersion:
      row.service==='PRINT'?(scene?.name??b.sceneCode??'—'):row.contract,enabled:undefined,
      available:row.service==='WORKFLOW'?!!flow:row.service==='PRINT'?!!scene:undefined};
  });
}
