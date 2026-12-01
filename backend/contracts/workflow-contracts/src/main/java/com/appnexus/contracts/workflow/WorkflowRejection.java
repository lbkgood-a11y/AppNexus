package com.appnexus.contracts.workflow;

import com.appnexus.error.ProtocolRejection;

/** 公开工作流调用的稳定拒绝；保留已有领域捕获点和受限协议状态。 */
public class WorkflowRejection extends ProtocolRejection {
    /**
     * @param code 稳定公开码，不包含单据原文或基础设施异常
     * @param status 已有拒绝状态，允许 400、403、404、409
     */
    public WorkflowRejection(String code, int status) {
        super(code, validatedStatus(status));
    }

    private static int validatedStatus(int status) {
        if (!java.util.Set.of(400, 403, 404, 409).contains(status)) {
            throw new IllegalArgumentException("WORKFLOW_STATUS_INVALID");
        }
        return status;
    }
}
