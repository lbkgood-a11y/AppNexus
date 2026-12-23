package com.appnexus.supplychain.project.api.project;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * 业务项目草稿的稳定输入契约。
 *
 * <p>标准数量、含税/不含税金额、税额、折算本币/报告币金额及佣金/FOB/CIF 折算额均由服务端统一计算
 * （金额 2 位、单价/数量/换算率 6 位、税率/比例 6 位、汇率 6 位，{@code HALF_UP}），忽略客户端传入的计算结果。
 * 法人本币由服务端从所选法人组织快照；两个报告币及对应汇率按 Q11 由人工在修订中录入。</p>
 */
public final class ProjectData {
    private ProjectData() {
    }

    /**
     * 项目草稿完整输入。保存时整体替换工作修订，未提交的明细行将被移除。
     *
     * @param projectNo 项目编号，租户内唯一，创建后不可修改
     * @param projectKind 项目形态 SALE_FOR_BUY 或 BUY_FOR_SALE，创建后不可修改
     * @param parentProjectId 可选父项目 UUID，须为同租户已生效项目且禁止自引用或成环
     * @param projectName 项目名称，必填，最多 200 字符
     * @param projectDate 立项业务日期，可空
     * @param projectMode 业务模式 BUY_FOR_SALE、SALE_FOR_BUY 或 CENTRAL_DIST（统购分销）
     * @param busiType 业务类型扩展编码，可空
     * @param tradeType 贸易类型字典值（复用 supply_trade_type），可空
     * @param businessElements 结构化业务要素编码列表，取值为 DOMESTIC_PURCHASE、IMPORT_PURCHASE、
     *                         DELEGATION_IMPORT_PURCHASE、DOMESTIC_SALE、EXPORT_SALE
     * @param companyId 法人组织 UUID，必填且须为已启用的法人组织
     * @param departmentId 业务部门 UUID，必填
     * @param staffId 业务员 UUID，必填
     * @param accountingGroupId 关联核算组 UUID，可空
     * @param customerId 主客户业务伙伴 UUID，可空
     * @param supplierId 主供应商业务伙伴 UUID，可空
     * @param trusterId 委托方业务伙伴 UUID，可空
     * @param effectiveDate 生效业务日期，草稿可空
     * @param expiryDate 失效业务日期（含当日），草稿可空
     * @param currency 项目原币 ISO 4217 编码，草稿可空
     * @param localRate 原币折本币手工汇率；与本币相同时服务端固定为 1
     * @param report1Currency 第一报告币 ISO 4217 编码（Q11 手工录入），可空
     * @param report1Rate 原币折第一报告币手工汇率（Q11），填写第一报告币时提交时必填
     * @param report2Currency 第二报告币 ISO 4217 编码（Q11 手工录入），可空
     * @param report2Rate 原币折第二报告币手工汇率（Q11），填写第二报告币时提交时必填
     * @param remark 修订备注，最多 1000 字符
     * @param changeReason 变更原因，仅变更草稿使用，提交变更审批时必填，最多 500 字符
     * @param purLines 采购规划明细列表，最多 2000 条
     * @param saleLines 销售规划明细列表，最多 2000 条
     */
    public record ProjectDraft(
            String projectNo,
            String projectKind,
            UUID parentProjectId,
            String projectName,
            LocalDate projectDate,
            String projectMode,
            String busiType,
            String tradeType,
            List<String> businessElements,
            UUID companyId,
            UUID departmentId,
            UUID staffId,
            UUID accountingGroupId,
            UUID customerId,
            UUID supplierId,
            UUID trusterId,
            LocalDate effectiveDate,
            LocalDate expiryDate,
            String currency,
            BigDecimal localRate,
            String report1Currency,
            BigDecimal report1Rate,
            String report2Currency,
            BigDecimal report2Rate,
            String remark,
            String changeReason,
            List<PurLineInput> purLines,
            List<SaleLineInput> saleLines) {
        /** @return 不可变业务要素副本 */
        public List<String> businessElements() {
            return businessElements == null ? List.of() : List.copyOf(businessElements);
        }

        /** @return 不可变采购明细副本 */
        public List<PurLineInput> purLines() {
            return purLines == null ? List.of() : List.copyOf(purLines);
        }

        /** @return 不可变销售明细副本 */
        public List<SaleLineInput> saleLines() {
            return saleLines == null ? List.of() : List.copyOf(saleLines);
        }
    }

    /**
     * 采购规划明细输入。
     *
     * @param lineKey 跨修订稳定明细标识；新增为空，由服务端生成 UUID
     * @param detailCategory 明细类别 PUR110（内贸采购）、PUR120（外贸进口）或 PUR121（代理进口）
     * @param linkedSaleLineKey 可选关联的销售明细稳定标识
     * @param productId 商品 UUID，必填
     * @param hsCode 海关商品编码，最多 32 字符
     * @param isSample 是否样品
     * @param expectDeliveryDate 预计交货业务日期
     * @param contractQty 合同/交易数量，大于 0
     * @param contractUnitId 交易计量单位 UUID，必填
     * @param standardUnitId 标准计量单位 UUID，为空时默认等于交易计量单位
     * @param conversionRate 交易单位折标准单位换算率，为空且同单位时默认 1
     * @param taxPrice 原币含税单价，非负
     * @param vatRate 增值税率小数形式（0 至 1，Q10 6 位精度），空按 0 处理
     * @param brightCmsRate 明佣比例（0 至 1，6 位精度），可空
     * @param darkCmsRate 暗佣比例（0 至 1，6 位精度），可空
     * @param fobAmt FOB 预估原币金额，可空
     * @param cifAmt CIF 预估原币金额，可空
     * @param batchNo 批次号（Q9 保留），最多 64 字符
     * @param produceDate 生产日期（Q9 保留）
     * @param invalidDate 失效日期（Q9 保留），不早于生产日期
     * @param remark 备注，最多 500 字符
     */
    public record PurLineInput(
            UUID lineKey,
            String detailCategory,
            UUID linkedSaleLineKey,
            UUID productId,
            String hsCode,
            Boolean isSample,
            LocalDate expectDeliveryDate,
            BigDecimal contractQty,
            UUID contractUnitId,
            UUID standardUnitId,
            BigDecimal conversionRate,
            BigDecimal taxPrice,
            BigDecimal vatRate,
            BigDecimal brightCmsRate,
            BigDecimal darkCmsRate,
            BigDecimal fobAmt,
            BigDecimal cifAmt,
            String batchNo,
            LocalDate produceDate,
            LocalDate invalidDate,
            String remark) {
    }

    /**
     * 销售规划明细输入。
     *
     * @param lineKey 跨修订稳定明细标识；新增为空，由服务端生成 UUID
     * @param detailCategory 明细类别 SALE110（内贸销售）或 SALE120（外贸出口）
     * @param linkedPurLineKey 可选关联的采购明细稳定标识
     * @param productId 商品 UUID，必填
     * @param hsCode 海关商品编码，最多 32 字符
     * @param isSample 是否样品
     * @param expectDeliveryDate 预计交货业务日期
     * @param contractQty 合同/交易数量，大于 0
     * @param contractUnitId 交易计量单位 UUID，必填
     * @param standardUnitId 标准计量单位 UUID，为空时默认等于交易计量单位
     * @param conversionRate 交易单位折标准单位换算率，为空且同单位时默认 1
     * @param taxPrice 原币含税单价，非负
     * @param vatRate 增值税率小数形式（0 至 1，Q10 6 位精度），空按 0 处理
     * @param brightCmsRate 明佣比例（0 至 1，6 位精度），可空
     * @param darkCmsRate 暗佣比例（0 至 1，6 位精度），可空
     * @param fobAmt FOB 预估原币金额，可空
     * @param cifAmt CIF 预估原币金额，可空
     * @param batchNo 批次号（Q9 保留），最多 64 字符
     * @param produceDate 生产日期（Q9 保留）
     * @param invalidDate 失效日期（Q9 保留），不早于生产日期
     * @param remark 备注，最多 500 字符
     */
    public record SaleLineInput(
            UUID lineKey,
            String detailCategory,
            UUID linkedPurLineKey,
            UUID productId,
            String hsCode,
            Boolean isSample,
            LocalDate expectDeliveryDate,
            BigDecimal contractQty,
            UUID contractUnitId,
            UUID standardUnitId,
            BigDecimal conversionRate,
            BigDecimal taxPrice,
            BigDecimal vatRate,
            BigDecimal brightCmsRate,
            BigDecimal darkCmsRate,
            BigDecimal fobAmt,
            BigDecimal cifAmt,
            String batchNo,
            LocalDate produceDate,
            LocalDate invalidDate,
            String remark) {
    }
}
