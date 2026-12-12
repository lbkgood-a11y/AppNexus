/** 验证明细状态和概览分母采用同一份后端结论。 */
import {describe, expect, it} from 'vitest';
import {canPublishCandidate, checkStatus, groupStatus, summarizeChecks, type ReadinessCheck} from './readiness';

const passed: ReadinessCheck = {operationCode:'list', category:'STATIC', code:'TYPE_ENABLED', ready:true, target:'Example'};
const skipped: ReadinessCheck = {...passed,code:'PUBLISHED_BINDING',ready:false,status:'NOT_APPLICABLE'};

describe('接入检查适用性',()=>{
  it('五个直接操作只统计十项，排除的检查不进入失败列表',()=>{
    const items = Array.from({length:5},()=>[passed,{...passed,code:'PAGE_RELATION'},skipped]).flat();
    expect(summarizeChecks(items)).toEqual({total:10,passed:10,excluded:5,outstanding:[]});
  });
  it('旧响应、待配置和未检查保留分母，未检查不能误报成功',()=>{
    const result=summarizeChecks([passed,{...passed,ready:false},{...skipped,status:'PENDING_CONFIGURATION'},
      {...skipped,status:'UNCHECKED'},skipped]);
    expect(result).toMatchObject({total:4,passed:1,excluded:1});
    expect(result.outstanding).toHaveLength(3);
    expect(checkStatus({status:'PASSED',ready:false})).toBe('UNCHECKED');
  });
  it('区分未返回、不适用与未通过',()=>{
    expect(groupStatus([])).toBe('UNCHECKED');
    expect(groupStatus([skipped])).toBe('NOT_APPLICABLE');
    expect(groupStatus([skipped,passed,{...passed,ready:false}])).toBe('FAILED');
    expect(summarizeChecks([skipped]).total).toBe(0);
  });
});

describe('候选发布就绪门禁', () => {
  const entry = {...passed, code:'PAGE_RELATION'};
  it('首次发布及陈旧版本修复不依赖旧绑定有效', () => {
    for (const status of ['PENDING_CONFIGURATION','FAILED'] as const)
      expect(canPublishCandidate([passed,entry,{...skipped,status}], ['list'])).toBe(true);
  });
  it('缺少检查、停用、未核验或入口关闭均阻断发布', () => {
    expect(canPublishCandidate([], [])).toBe(false);
    expect(canPublishCandidate([{...passed,ready:false}], [])).toBe(false);
    expect(canPublishCandidate([passed], ['list'])).toBe(false);
    expect(canPublishCandidate([passed,{...entry,status:'UNCHECKED'}], ['list'])).toBe(false);
    expect(canPublishCandidate([passed,{...entry,ready:false}], ['list'])).toBe(false);
  });
});
