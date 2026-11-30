package com.appnexus.workflow.api;
import java.util.*;
import com.appnexus.contracts.workflow.*;
import com.appnexus.workflow.core.WorkflowModel;
/** 工作流HTTP公开用例契约；禁止向入口泄漏Flowable引擎、Mapper和内部实现。 */
public interface WorkflowManagement {
 /** 工作流内置调度入口的固定系统操作。 */
 String PROCESS_JOBS="WorkflowJob.process";
 /** 仅进程内调度入口持有的固定系统准入。 */
 String JOB_WORKER_AUTHORITY="system.workflow.job:process";
  /** 工作台页与同一授权范围的筛选总数，类型选项不随筛选收窄。 */
  public record WorkbenchPage(List<Map<String,Object>> items, long total, List<String> objectTypes,
      WorkbenchOverview overview) {}

  /** 本人工作台统计及日历；每天的最近记录与总数分别读取。 */
  public record WorkbenchOverview(long todo, long done, long started, long overdue,
      List<Map<String,Object>> outcomes, List<Map<String,Object>> nearest,
      List<WorkbenchDay> days) {}

  /** 浏览器本地日历一天的待办统计和最早四条截止任务。 */
  public record WorkbenchDay(String date, long count, List<Map<String,Object>> items) {}

  /**
   * 对已授权视图分页，并可按浏览器时区计算本人概览。
   * @param c 可信租户和操作账号
   * @param view 固定视图；instances 需要运维权限
   * @param page 从 1 开始的页码
   * @param pageSize 每页 1 至 100 条
   * @param keyword 最多 200 字符的字面查询；缺省不过滤
   * @param objectType 最多 100 字符的对象类型；缺省不过滤
   * @param overdue 仅待办可按本次读取的统一时点筛选超时
   * @param zone 缺省不加载概览；提供时按该时区计算五个日历日
   * @return 当前页、总数、类型选项及可选概览
   */
  WorkbenchPage workbench(WorkflowContext c, String view, int page, int pageSize,
      String keyword, String objectType, boolean overdue, String zone);

 /** 工作流公开操作；可信主体、功能权限、实例归属、版本及幂等在原用例逐次复核。 */
 List<WorkflowBusiness.Capability> businesses(WorkflowContext c);
 /** 工作流公开操作；可信主体、功能权限、实例归属、版本及幂等在原用例逐次复核。 */
 Map<String, Object> configuration(WorkflowContext c);
 /** 工作流公开操作；可信主体、功能权限、实例归属、版本及幂等在原用例逐次复核。 */
 List<Map<String, Object>> definitions(WorkflowContext c);
 /** 工作流公开操作；可信主体、功能权限、实例归属、版本及幂等在原用例逐次复核。 */
 List<String> validate(WorkflowContext c, WorkflowModel m);
 /** 工作流公开操作；可信主体、功能权限、实例归属、版本及幂等在原用例逐次复核。 */
 Object save(WorkflowContext c, String id, long revision, WorkflowModel m);
 /** 工作流公开操作；可信主体、功能权限、实例归属、版本及幂等在原用例逐次复核。 */
 Object publish(WorkflowContext c, String id, long revision);
 /** 工作流公开操作；可信主体、功能权限、实例归属、版本及幂等在原用例逐次复核。 */
 Object disable(WorkflowContext c, String id, long revision, String reason);
 /** 工作流公开操作；可信主体、功能权限、实例归属、版本及幂等在原用例逐次复核。 */
 List<Map<String, Object>> versions(WorkflowContext c, String id);
 /** 工作流公开操作；可信主体、功能权限、实例归属、版本及幂等在原用例逐次复核。 */
 Object start(WorkflowContext c,
      String objectType,
      String objectId,
      long objectVersion,
      String organization,
      String purpose,
      String entry);
 /** 工作流公开操作；可信主体、功能权限、实例归属、版本及幂等在原用例逐次复核。 */
 List<Map<String, Object>> tasks(WorkflowContext c, String view);
 /** 工作流公开操作；可信主体、功能权限、实例归属、版本及幂等在原用例逐次复核。 */
 List<Map<String, Object>> instances(WorkflowContext c);
 /** 工作流公开操作；可信主体、功能权限、实例归属、版本及幂等在原用例逐次复核。 */
 Map<String, Object> detail(WorkflowContext c, String id);
 /** 工作流公开操作；可信主体、功能权限、实例归属、版本及幂等在原用例逐次复核。 */
 Map<String, Object> task(WorkflowContext c, String taskId);
 /** 工作流公开操作；可信主体、功能权限、实例归属、版本及幂等在原用例逐次复核。 */
 Object complete(WorkflowContext c, String taskId, String action, Map<String, String> values);
 /** 工作流公开操作；可信主体、功能权限、实例归属、版本及幂等在原用例逐次复核。 */
 Object complete(WorkflowContext c, String taskId, String action, Map<String, String> values, String comment);
 /** 工作流公开操作；可信主体、功能权限、实例归属、版本及幂等在原用例逐次复核。 */
 Object reassign(WorkflowContext c, String taskId, String actor, String reason);
 /** 工作流公开操作；可信主体、功能权限、实例归属、版本及幂等在原用例逐次复核。 */
 Object retry(WorkflowContext c, String id, String reason);
 /** 工作流公开操作；可信主体、功能权限、实例归属、版本及幂等在原用例逐次复核。 */
 Object withdraw(WorkflowContext c, String id, String reason);
}
