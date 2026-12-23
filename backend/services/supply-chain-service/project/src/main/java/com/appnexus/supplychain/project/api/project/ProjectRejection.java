package com.appnexus.supplychain.project.api.project;

import com.appnexus.contracts.businessobject.BusinessObjects.Rejection;

/**
 * 业务项目接口的稳定业务拒绝。可携带发生校验错误的字段位置与面向用户的中文说明，
 * 不暴露数据库细节、内部策略或越权记录的存在性。
 */
public final class ProjectRejection extends Rejection {
    private final String field;
    private final String detail;

    /**
     * @param status HTTP 状态码
     * @param code 稳定业务错误码
     */
    public ProjectRejection(int status, String code) {
        this(status, code, null, null);
    }

    /**
     * @param status HTTP 状态码
     * @param code 稳定业务错误码
     * @param field 发生校验错误的输入字段位置；与具体字段无关时为空
     * @param detail 面向用户的中文说明，不含敏感原文
     */
    public ProjectRejection(int status, String code, String field, String detail) {
        super(status, code);
        this.field = field;
        this.detail = detail;
    }

    /** @return 错误字段位置，可空 */
    public String field() {
        return field;
    }

    /** @return 面向用户的中文说明，可空 */
    public String detail() {
        return detail;
    }
}
