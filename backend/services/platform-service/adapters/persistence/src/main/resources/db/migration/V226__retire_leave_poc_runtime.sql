-- 退役前要求已完成在途请假与终态交付；保留历史单据、实例、发布版本和授权关联。
CREATE TEMPORARY TABLE leave_poc_retirement_check (
  remaining BIGINT NOT NULL,
  CONSTRAINT ck_leave_poc_retirement_drained CHECK (remaining = 0)
);

INSERT INTO leave_poc_retirement_check (remaining)
SELECT COUNT(*)
FROM wf_instance instance
WHERE instance.object_type = 'LeaveRequest'
  AND (instance.state = 'RUNNING' OR EXISTS (
    SELECT 1 FROM wf_job job
    WHERE job.tenant_id = instance.tenant_id AND job.instance_id = instance.id
      AND job.kind = 'TERMINAL' AND job.state NOT IN ('DONE', 'CANCELLED')
  ));

DROP TEMPORARY TABLE leave_poc_retirement_check;

-- 停用历史定义及专用权限，已保存的流程和安全审计仍可追溯。
UPDATE wf_definition
SET enabled = FALSE, revision = revision + 1
WHERE enabled = TRUE AND JSON_UNQUOTE(JSON_EXTRACT(model, '$.objectType')) = 'LeaveRequest';

UPDATE access_permission
SET enabled = FALSE, version = version + 1
WHERE scope_type = 'TENANT' AND resource = 'leave.request' AND enabled = TRUE;
