/**
 * 职责为在协议自有表执行管理查询、权限谓词和字段投影。依赖边界为 MyBatis、
 * 协议应用端口和平台公开授权，不访问其他上下文表。当前接通管理查询、草稿删除与下游协议引用。
 */
package com.appnexus.supplychain.agreement.adapter.persistence.agreement;
