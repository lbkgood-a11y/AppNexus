package com.appnexus.masterdata.organization;

import java.time.Instant;
import java.util.*;

/** 组织领域应用端口；租户身份由适配器获取，版本号用于拒绝并发覆盖。 */
public interface OrganizationStructure {
    record Type(UUID id,String code,String name,boolean enabled,long version) {}
    /**
     * 组织单元。{@code localCurrency} 是法人组织本币快照，ISO 4217 三位代码；
     * 仅类型编码为 {@code LEGAL_ENTITY} 的单元填写，其他类型必须为空。
     */
    record Unit(UUID id,String code,UUID typeId,UUID parentId,String name,boolean enabled,long version,String localCurrency) {}
    record Relation(UUID id,String relationType,UUID sourceId,UUID targetId,long version) {}
    record Position(UUID id,UUID organizationId,String code,String name,boolean enabled,long version) {}
    /** 人员岗位任职；personId 属于主数据人员，禁止传租户成员 ID；startsAt/endsAt 为 UTC，结束可空，版本从 0 递增。 */
    record Assignment(UUID id,UUID personId,UUID positionId,Instant startsAt,Instant endsAt,boolean enabled,long version) {}
    record Leader(UUID organizationId,UUID assignmentId) {}
    record Person(UUID id,String displayName) {}
    record Impact(int children,int relations,int positions,int activeAssignments,int leaders) {}
    List<Type> types(); Type createType(String code,String name); Type updateType(UUID id,String name,boolean enabled,long version);
    List<Unit> units();
    /**
     * 按组织 UUID 批量读取当前主体可见范围内的组织单元。
     *
     * @param ids 待读取的组织 UUID 集合
     * @return 授权范围内的组织单元列表
     */
    default List<Unit> units(Collection<UUID> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        Set<UUID> target = Set.copyOf(ids);
        return units().stream().filter(unit -> target.contains(unit.id())).toList();
    }

    /**
     * 基于显式可信租户上下文按组织 UUID 批量读取当前主体可见范围内的组织单元，不依赖 Web 请求绑定。
     *
     * @param context 可信租户和成员
     * @param ids 待读取的组织 UUID 集合
     * @return 授权范围内的组织单元列表
     */
    default List<Unit> units(com.appnexus.platform.tenant.VerifiedTenantContext context, Collection<UUID> ids) {
        return units(ids);
    }
    /**
     * 新建组织单元。
     * @param code 本租户固定组织编码
     * @param typeId 启用的组织类型
     * @param parentId 可空父组织
     * @param name 组织名称
     * @param localCurrency 法人组织本币 ISO 4217；类型为 LEGAL_ENTITY 时必填，其他类型必须为空
     */
    Unit createUnit(String code,UUID typeId,UUID parentId,String name,String localCurrency);
    /**
     * 修改组织单元。
     * @param id 组织标识
     * @param name 新名称
     * @param enabled 启停
     * @param version 原记录版本
     * @param localCurrency 法人组织本币 ISO 4217；类型为 LEGAL_ENTITY 时必填，其他类型必须为空
     */
    Unit updateUnit(UUID id,String name,boolean enabled,long version,String localCurrency);
    Unit moveUnit(UUID id,UUID parentId,long version); Impact impact(UUID id);
    List<Relation> relations(); Relation createRelation(String relationType,UUID sourceId,UUID targetId); void deleteRelation(UUID id,long version);
    List<Position> positions(); Position createPosition(UUID organizationId,String code,String name); Position updatePosition(UUID id,String name,boolean enabled,long version);
    List<Assignment> assignments(); Assignment createAssignment(UUID personId,UUID positionId,Instant startsAt,Instant endsAt); Assignment updateAssignment(UUID id,Instant endsAt,boolean enabled,long version);
    List<Leader> leaders(); void setLeader(UUID organizationId,UUID assignmentId,boolean selected);
    List<Person> persons();
}
