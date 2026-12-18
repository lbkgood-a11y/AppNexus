/**
 * 核算组持久化适配器包。
 *
 * <p>职责：通过受控 MyBatis SQL 实现核算组与适用部门的事务读写、树锁、深度重算及统一行数据范围编译。
 * <p>边界：仅服务于核算组应用端口，不得绕过可信租户上下文或暴露给 Web 层。
 */
package com.appnexus.masterdata.adapter.persistence.accountinggroup;
