/** 接入检查只消费服务端的适用性结论，不能从过滤后的菜单或操作名推断。 */
export type CheckStatus = 'PASSED' | 'FAILED' | 'PENDING_CONFIGURATION' | 'NOT_APPLICABLE' | 'UNCHECKED';

/** 旧服务只返回 ready，缺少布尔值或出现未知状态均不得视为通过。 */
export interface ReadinessCheck {
  operationCode: string;
  category: string;
  code: string;
  ready: boolean;
  target: string;
  status?: CheckStatus;
}

/** 兼容旧响应，仅明确的不适用可跳过，冲突状态按未核实处理。 */
export function checkStatus(item: Pick<ReadinessCheck,'status'|'ready'>): CheckStatus {
  if (item.status === undefined) return item.ready === true ? 'PASSED' : item.ready === false ? 'FAILED' : 'UNCHECKED';
  if (item.status === 'NOT_APPLICABLE' || item.status === 'PENDING_CONFIGURATION' || item.status === 'FAILED') return item.status;
  return item.status === 'PASSED' && item.ready === true ? 'PASSED' : 'UNCHECKED';
}

/** 相同行存在多个目标时保留最需要处理的结论；没有记录与明确不适用严格区分。 */
export function groupStatus(items: ReadinessCheck[]): CheckStatus {
  const states = items.map(checkStatus);
  return (['FAILED','PENDING_CONFIGURATION','UNCHECKED','PASSED','NOT_APPLICABLE'] as const)
    .find(status => states.includes(status)) ?? 'UNCHECKED';
}

/** 返回实际分母、通过数和待处理明细，零分母由界面展示为无适用项。 */
export function summarizeChecks(items: ReadinessCheck[]) {
  const applicable = items.filter(item => checkStatus(item) !== 'NOT_APPLICABLE');
  const outstanding = applicable.filter(item => checkStatus(item) !== 'PASSED');
  return { total: applicable.length, passed: applicable.length - outstanding.length,
    excluded: items.length - applicable.length, outstanding };
}
