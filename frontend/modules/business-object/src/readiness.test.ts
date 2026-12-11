/** 验证明细状态和概览分母采用同一份后端结论。 */
import {describe, expect, it} from 'vitest';
import {checkStatus, groupStatus, summarizeChecks, type ReadinessCheck} from './readiness';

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
