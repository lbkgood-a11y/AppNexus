package com.appnexus.supplychain.project.domain.project;

import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 结构化业务要素编码，取代旧版硬编码中文关键词匹配。
 */
public enum ProjectElement {
    /** 内贸采购（要求存在采购规划明细）。 */
    DOMESTIC_PURCHASE(true, false),
    /** 外贸进口（要求存在采购规划明细）。 */
    IMPORT_PURCHASE(true, false),
    /** 代理进口（要求存在采购规划明细，涵盖 PUR121）。 */
    DELEGATION_IMPORT_PURCHASE(true, false),
    /** 内贸销售（要求存在销售规划明细）。 */
    DOMESTIC_SALE(false, true),
    /** 外贸出口（要求存在销售规划明细）。 */
    EXPORT_SALE(false, true);

    private final boolean purchase;
    private final boolean sale;

    ProjectElement(boolean purchase, boolean sale) {
        this.purchase = purchase;
        this.sale = sale;
    }

    /** @return 是否要求存在至少一条采购明细 */
    public boolean requiresPurchaseLine() {
        return purchase;
    }

    /** @return 是否要求存在至少一条销售明细 */
    public boolean requiresSaleLine() {
        return sale;
    }

    /** @return 目标要素集合对应的采购明细类别编码集合 */
    public static Set<ProjectDetailCategory> requiredPurchaseCategories(Collection<ProjectElement> elements) {
        Set<ProjectDetailCategory> result = EnumSet.noneOf(ProjectDetailCategory.class);
        for (ProjectElement element : elements) {
            switch (element) {
                case DOMESTIC_PURCHASE -> result.add(ProjectDetailCategory.PUR110);
                case IMPORT_PURCHASE -> result.add(ProjectDetailCategory.PUR120);
                case DELEGATION_IMPORT_PURCHASE -> result.add(ProjectDetailCategory.PUR121);
                default -> { }
            }
        }
        return result;
    }

    /** @return 目标要素集合对应的销售明细类别编码集合 */
    public static Set<ProjectDetailCategory> requiredSaleCategories(Collection<ProjectElement> elements) {
        Set<ProjectDetailCategory> result = EnumSet.noneOf(ProjectDetailCategory.class);
        for (ProjectElement element : elements) {
            switch (element) {
                case DOMESTIC_SALE -> result.add(ProjectDetailCategory.SALE110);
                case EXPORT_SALE -> result.add(ProjectDetailCategory.SALE120);
                default -> { }
            }
        }
        return result;
    }

    /**
     * 解析逗号分隔的业务要素存储串。
     *
     * @param stored 持久化字符串，可空
     * @return 解析后的有序去重枚举集合
     * @throws IllegalArgumentException 存在未知编码时抛出
     */
    public static Set<ProjectElement> parse(String stored) {
        Set<ProjectElement> set = EnumSet.noneOf(ProjectElement.class);
        if (stored == null || stored.isBlank()) {
            return set;
        }
        for (String token : stored.split(",")) {
            String value = token.trim();
            if (!value.isEmpty()) {
                set.add(ProjectElement.valueOf(value));
            }
        }
        return set;
    }

    /**
     * 解析外部输入的编码列表。
     *
     * @param raw 外部编码集合，可空
     * @return 去重且稳定排序的枚举集合
     * @throws IllegalArgumentException 存在未知编码时抛出
     */
    public static Set<ProjectElement> fromCodes(List<String> raw) {
        Set<ProjectElement> set = EnumSet.noneOf(ProjectElement.class);
        if (raw == null) {
            return set;
        }
        for (String code : raw) {
            if (code == null || code.isBlank()) {
                continue;
            }
            set.add(ProjectElement.valueOf(code.trim()));
        }
        return set;
    }

    /** @return 规范化后的逗号分隔持久化值，空集合返回 {@code null} */
    public static String format(Collection<ProjectElement> elements) {
        if (elements == null || elements.isEmpty()) {
            return null;
        }
        return EnumSet.copyOf(elements).stream().map(Enum::name).collect(Collectors.joining(","));
    }
}
