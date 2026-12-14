/** 职责为将第一方 HTTP 请求转换为协议查询。依赖边界为协议公开用例以及宿主认证和 Spring Web，不直接访问数据库。 当前接通管理读取、草稿删除与下游协议引用。 */
package com.appnexus.supplychain.agreement.adapter.web.agreement;
