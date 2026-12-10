import type { Descriptor } from "./index";

/**
 * 仅投影当前能力声明的回执与业务状态，不推断未声明结果，也不参与状态更新。
 * @param descriptor 当前管理域已授权的只读对象声明
 * @returns 每条记录对应一个操作和能力声明的结果
 */
export function declaredOutcomes(descriptor: Descriptor) {
  return descriptor.operations.flatMap(operation =>
    operation.interaction.capabilities.flatMap(capability => {
      return capability.outcomes.map(result => ({
        operation: operation.operationId,
        reference: capability.reference,
        result,
        state: capability.outcomeStates && Object.prototype.hasOwnProperty.call(capability.outcomeStates,result)
          ? capability.outcomeStates[result] : "—"
      }));
    })
  );
}
