import { describe, expect, it } from 'vitest';
import { diffBindings, governanceBucket, isTenantConfigurable, resolveGovernanceTier } from './bindingDiff';
import type { Binding, CatalogRow, Descriptor } from './index';

const baseBinding = (overrides: Partial<Binding> = {}): Binding => ({
  id: 'b1',
  name: '默认审批',
  definitionId: 'wf-1',
  definitionVersion: 1,
  operationCode: 'issue',
  service: 'WORKFLOW',
  operationId: 'Order.issue',
  sceneCode: null,
  conditions: [],
  ...overrides
});

const stubDescriptor = (category: Descriptor['category']): Descriptor => ({
  objectType: 'Demo',
  nameZh: '示例',
  nameEn: 'Demo',
  module: 'master-data',
  version: 1,
  category,
  fields: [],
  operations: []
});

describe('bindingDiff', () => {
  it('classifies added, modified, unchanged, and removed bindings accurately', () => {
    const published: Binding[] = [
      baseBinding({ id: 'keep', name: '不变规则' }),
      baseBinding({ id: 'edit', name: '原审批', definitionVersion: 1 }),
      baseBinding({ id: 'drop', name: '待删除规则', service: 'PRINT', definitionId: null, definitionVersion: 0, sceneCode: 'S1' })
    ];
    const draft: Binding[] = [
      baseBinding({ id: 'keep', name: '不变规则' }),
      baseBinding({ id: 'edit', name: '升级审批', definitionVersion: 2 }),
      baseBinding({ id: 'add', name: '新增规则', conditions: [{ field: 'amount', operator: 'GT', value: '100' }] })
    ];

    const rows = diffBindings(draft, published);
    expect(rows.map(r => [r.id, r.status])).toEqual([
      ['keep', 'unchanged'],
      ['edit', 'modified'],
      ['add', 'added'],
      ['drop', 'removed']
    ]);
    expect(rows.find(r => r.id === 'add')?.draftSummary).toContain('amount GT 100');
  });

  it('derives governance bucket and tenant configurable flag from backend metadata', () => {
    const sys: CatalogRow = { descriptor: stubDescriptor('SYSTEM'), enabled: false, revision: 0, governanceTier: 'SYSTEM_RESOURCE', tenantConfigurable: false };
    const basic: CatalogRow = { descriptor: stubDescriptor('MASTER_DATA'), enabled: true, revision: 1, governanceTier: 'BASIC_BUSINESS_OBJECT', tenantConfigurable: false };
    const cfg: CatalogRow = { descriptor: stubDescriptor('TRANSACTION'), enabled: true, revision: 2, governanceTier: 'CONFIGURABLE_BUSINESS_OBJECT', tenantConfigurable: true };

    expect(governanceBucket(sys)).toBe('system');
    expect(governanceBucket(basic)).toBe('business');
    expect(governanceBucket(cfg)).toBe('business');
    expect(isTenantConfigurable(sys)).toBe(false);
    expect(isTenantConfigurable(basic)).toBe(false);
    expect(isTenantConfigurable(cfg)).toBe(true);
    expect(resolveGovernanceTier({ descriptor: stubDescriptor('SYSTEM'), enabled: false, revision: 0 })).toBe('SYSTEM_RESOURCE');
  });
});
