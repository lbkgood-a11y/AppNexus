/**
 * 供应链业务项目纯领域模型与计算规则包。
 *
 * <p>职责：封装项目聚合状态机（立项、审批、变更、终止、完结、重开、过期）、结构化业务要素校验、
 * 双单位换算、含税/不含税/税额、明暗佣金、FOB/CIF 折算及父项目防环校验。
 * 依赖边界：仅允许依赖 JDK 标准库与本包类型；禁止依赖 Spring、MyBatis、Jackson、数据库及任何外层适配器或 {@code api/application} 包。
 * 状态：阶段 1 正式实现。</p>
 */
package com.appnexus.supplychain.project.domain.project;
