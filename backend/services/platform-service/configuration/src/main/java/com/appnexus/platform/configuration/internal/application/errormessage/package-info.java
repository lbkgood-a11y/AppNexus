/**
 * 职责为平台错误文案草稿和发布生命周期。
 * 依赖边界仅允许平台公开授权端口和配置存储、事务端口；禁止依赖 HTTP、Mapper 或前端。
 * 公开入口由 ErrorMessageManagement 提供，本包实现已接线的双语草稿、预览、发布和回滚。
 */
package com.appnexus.platform.configuration.internal.application.errormessage;
