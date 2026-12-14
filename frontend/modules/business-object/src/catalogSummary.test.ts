import { describe, expect, it } from 'vitest';
import type { CatalogRow, Descriptor } from './index';
import {
  formatModuleLabel,
  hasDataAccessGovernance,
  matchesPlatformCatalogFilter,
  matchesTenantWorkbenchFilter,
  resolveCapabilities,
  resolveCatalogCapabilities,
  resolveConfigurationStatus,
  resolveGovernanceSummary
} from './catalogSummary';

function descriptor(overrides: Partial<Descriptor> = {}): Descriptor {
  return {
    objectType: 'BulkInboundNotice',
    nameZh: '入仓通知单',
    nameEn: 'Inbound notice',
    module: 'bulk-warehousing',
    version: 3,
    category: 'TRANSACTION',
    fields: [],
    operations: [
      {
        operationCode: 'submit',
        nameZh: '提交',
        nameEn: 'Submit',
        permissionCode: 'notice:submit',
        operationId: 'BulkInboundNotice.submit',
        pageOperation: {
          pageKey: 'inbound',
          pagePath: '/warehousing/inbound-notices',
          nameZh: '提交',
          nameEn: 'Submit',
          method: 'POST',
          apiPath: '/api/bulk-inbound-notices/{id}/submit'
        },
        interaction: {
          code: 'BulkInboundNotice.submit',
          version: 1,
          objectType: 'BulkInboundNotice',
          operationCode: 'submit',
          trigger: 'USER_ACTION',
          capabilities: [
            {
              service: 'WORKFLOW',
              completion: 'CALLBACK',
              reference: 'approval',
              purpose: 'approval',
              fields: [],
              outcomes: ['APPROVED']
            }
          ]
        }
      }
    ],
    codingFields: [{ field: 'documentNo', operationCode: 'create', maxLength: 64 }],
    dataAccess: {
      scope: 'TENANT',
      resources: [{ resource: 'bw.notice', nameZh: '入仓通知', nameEn: 'Notice', fields: [] }],
      dimensions: [],
      operationScopes: { submit: ['ALL'] }
    },
    ...overrides
  };
}

describe('catalogSummary', () => {
  it('prefers server capabilities in canonical order and appends DATA_ACCESS on platform view', () => {
    const row: CatalogRow = {
      descriptor: descriptor(),
      enabled: true,
      revision: 1,
      governanceTier: 'CONFIGURABLE_BUSINESS_OBJECT',
      tenantConfigurable: true,
      capabilities: ['CODING', 'WORKFLOW', 'LINK']
    };
    expect(resolveCapabilities(row)).toEqual(['WORKFLOW', 'CODING', 'LINK']);
    expect(hasDataAccessGovernance(row.descriptor)).toBe(true);
    expect(resolveCatalogCapabilities(row)).toEqual(['WORKFLOW', 'CODING', 'LINK', 'DATA_ACCESS']);
  });

  it('falls back to descriptor capabilities and entry counts when server summaries are absent', () => {
    const row: CatalogRow = {
      descriptor: descriptor(),
      enabled: true,
      revision: 0
    };
    expect(resolveCapabilities(row)).toEqual(['WORKFLOW', 'CODING']);
    expect(resolveGovernanceSummary(row)).toEqual({
      grantCount: 0,
      totalEntryCount: 1,
      disabledEntryCount: 0
    });
    expect(resolveConfigurationStatus(row)).toBe('UNCONFIGURED');
  });

  it('formats known modules via i18n and falls back to raw module code for unknown ones', () => {
    const dict: Record<string, string> = {
      'businessObject.modules.bulk-warehousing': '大宗仓储'
    };
    const t = (key: string) => dict[key] ?? key;
    const te = (key: string) => key in dict;
    expect(formatModuleLabel('bulk-warehousing', t, te)).toBe('大宗仓储');
    expect(formatModuleLabel('future-domain', t, te)).toBe('future-domain');
  });

  it('filters platform catalog rows by bucket, tier, module, capability, state, and localized keyword', () => {
    const row: CatalogRow = {
      descriptor: descriptor(),
      enabled: true,
      revision: 1,
      governanceTier: 'CONFIGURABLE_BUSINESS_OBJECT',
      tenantConfigurable: true,
      capabilities: ['WORKFLOW', 'CODING']
    };
    expect(matchesPlatformCatalogFilter(row, {
      bucket: 'business',
      keyword: '大宗仓储',
      tier: 'CONFIGURABLE_BUSINESS_OBJECT',
      module: 'bulk-warehousing',
      capability: 'WORKFLOW',
      category: 'TRANSACTION',
      state: 'enabled'
    }, '大宗仓储')).toBe(true);

    expect(matchesPlatformCatalogFilter(row, {
      bucket: 'business',
      keyword: '',
      capability: 'PRINT'
    }, '大宗仓储')).toBe(false);

    expect(matchesPlatformCatalogFilter(row, {
      bucket: 'system',
      keyword: ''
    }, '大宗仓储')).toBe(false);
  });

  it('filters tenant workbench rows by configuration status tab and capability', () => {
    const draftRow: CatalogRow = {
      descriptor: descriptor(),
      enabled: true,
      revision: 2,
      governanceTier: 'CONFIGURABLE_BUSINESS_OBJECT',
      tenantConfigurable: true,
      capabilities: ['WORKFLOW', 'CODING'],
      configurationSummary: {
        publishedVersion: 1,
        publishedBindingCount: 1,
        draftBindingCount: 2,
        hasDraftChanges: true,
        encoderCount: 1,
        enabledEncoderCount: 1,
        creationEnabled: false,
        activeOperationPlanCount: 0,
        linkMode: 'OFF',
        status: 'DRAFT_PENDING'
      }
    };
    expect(matchesTenantWorkbenchFilter(draftRow, {
      statusTab: 'DRAFT_PENDING',
      keyword: '通知单',
      capability: 'CODING',
      module: 'bulk-warehousing'
    }, '大宗仓储')).toBe(true);

    expect(matchesTenantWorkbenchFilter(draftRow, {
      statusTab: 'CONFIGURED',
      keyword: ''
    }, '大宗仓储')).toBe(false);
  });
});
