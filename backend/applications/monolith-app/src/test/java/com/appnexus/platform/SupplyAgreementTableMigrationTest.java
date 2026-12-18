package com.appnexus.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.mysql.MySQLContainer;

/** 在真实 MySQL 上验证协议六表重建后的历史记录、生成列及租户约束。 */
class SupplyAgreementTableMigrationTest {
    private static final List<String> TABLES = List.of("agr_agreement", "agr_agreement_revision",
            "agr_agreement_line", "agr_agreement_settlement", "agr_agreement_term", "agr_agreement_approval");

    @Test
    void rebuildsSixTablesWithoutLosingHistoryOrTenantConstraints() {
        try (var mysql = new MySQLContainer("mysql:8.4")) {
            mysql.start();
            var source = new DriverManagerDataSource(mysql.getJdbcUrl()
                    + "?preserveInstants=true&connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true",
                    mysql.getUsername(), mysql.getPassword());
            var jdbc = new JdbcTemplate(source);
            Flyway.configure().dataSource(source).target("268").load().migrate();
            seedAgreementWithApproval(jdbc);
            var before = snapshot(jdbc);

            var flyway = Flyway.configure().dataSource(source).target("269").load();
            assertThat(flyway.migrate().migrationsExecuted).isEqualTo(1);
            flyway.validate();
            assertThat(snapshot(jdbc)).usingRecursiveComparison().isEqualTo(before);
            assertThat(jdbc.queryForList("""
                    SELECT table_name FROM information_schema.tables
                    WHERE table_schema = DATABASE()
                      AND REGEXP_LIKE(table_name, '^(agr_)?agreement(_(revision|line|settlement|term|approval))?($|_v269_)')
                    """, String.class)).containsExactlyInAnyOrderElementsOf(TABLES);
            assertThat(jdbc.queryForObject("""
                    SELECT COUNT(*) FROM information_schema.referential_constraints
                    WHERE constraint_schema = DATABASE()
                      AND constraint_name = 'fk_agr_agreement_working_revision'
                      AND table_name = 'agr_agreement' AND referenced_table_name = 'agr_agreement_revision'
                    """, Integer.class)).isEqualTo(1);
            assertThatThrownBy(() -> jdbc.update("UPDATE agr_agreement_line SET tenant_id = UNHEX(REPEAT('02', 16))"))
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("fk_agr_agreement_line_revision");
            assertThatThrownBy(() -> jdbc.update("UPDATE agr_agreement_line SET customer_id = NULL"))
                    .hasMessageContaining("ck_agr_agreement_line_inherits_customer");
            assertThat(flyway.migrate().migrationsExecuted).isZero();
        }
    }

    /** @param jdbc 已迁移至 V268 的隔离数据库连接，用于写入六表及循环引用的升级样本 */
    private void seedAgreementWithApproval(JdbcTemplate jdbc) {
        jdbc.update("""
                INSERT INTO agr_agreement (id, tenant_id, agreement_no, agreement_type, status,
                    pending_action, approval_state, approval_round, approval_instance_id, approval_applicant_id,
                    company_id, department_id, staff_id, created_by, created_at, updated_at)
                VALUES (UNHEX(REPEAT('11', 16)), UNHEX(REPEAT('01', 16)), 'AGR-269', 'TRIPARTITE', 'EFFECTIVE',
                    'CHANGE', 'SUBMITTED', 1, 'test-instance', UNHEX(REPEAT('31', 16)),
                    UNHEX(REPEAT('41', 16)), UNHEX(REPEAT('42', 16)), UNHEX(REPEAT('43', 16)),
                    UNHEX(REPEAT('31', 16)), '2026-11-30 01:02:03.456789', '2026-12-01 04:05:06.789123')
                """);
        jdbc.update("""
                INSERT INTO agr_agreement_revision (id, tenant_id, agreement_id, revision_kind, revision_status,
                    revision_no, company_id, department_id, staff_id, counterparty_id, customer_id, local_currency)
                SELECT UNHEX(REPEAT('21', 16)), tenant_id, id, 'CREATE', 'EFFECTIVE',
                    1, company_id, department_id, staff_id, UNHEX(REPEAT('51', 16)), UNHEX(REPEAT('52', 16)), 'CNY'
                FROM agr_agreement WHERE agreement_no = 'AGR-269'
                """);
        jdbc.update("""
                INSERT INTO agr_agreement_revision (id, tenant_id, agreement_id, revision_kind, revision_status,
                    base_revision_id, company_id, department_id, staff_id, counterparty_id, customer_id, local_currency)
                SELECT UNHEX(REPEAT('22', 16)), tenant_id, agreement_id, 'CHANGE', 'SUBMITTED',
                    id, company_id, department_id, staff_id, counterparty_id, customer_id, local_currency
                FROM agr_agreement_revision WHERE id = UNHEX(REPEAT('21', 16))
                """);
        jdbc.update("""
                UPDATE agr_agreement SET current_revision_id = UNHEX(REPEAT('21', 16)),
                    working_revision_id = UNHEX(REPEAT('22', 16)), revision_no = 1
                WHERE agreement_no = 'AGR-269'
                """);
        jdbc.update("""
                INSERT INTO agr_agreement_line (id, tenant_id, revision_id, line_key, sort_order,
                    product_id, unit_id, quantity, customer_id, inherits_customer)
                SELECT UNHEX(REPEAT('61', 16)), tenant_id, id, UNHEX(REPEAT('71', 16)), 1,
                    UNHEX(REPEAT('81', 16)), UNHEX(REPEAT('82', 16)), 2.500000, customer_id, TRUE
                FROM agr_agreement_revision WHERE id = UNHEX(REPEAT('22', 16))
                """);
        jdbc.update("""
                INSERT INTO agr_agreement_settlement (id, tenant_id, revision_id, sort_order, side,
                    timing, payment_method, due_date_basis, ratio)
                SELECT UNHEX(REPEAT('62', 16)), tenant_id, id, 1, 'SALES',
                    '预付', '银行转账', '签约日', 1.0000
                FROM agr_agreement_revision WHERE id = UNHEX(REPEAT('22', 16))
                """);
        jdbc.update("""
                INSERT INTO agr_agreement_term (id, tenant_id, revision_id, sort_order, term_level, title, content)
                SELECT UNHEX(REPEAT('63', 16)), tenant_id, id, 1, 1, '交付', '按协议约定交付'
                FROM agr_agreement_revision WHERE id = UNHEX(REPEAT('22', 16))
                """);
        jdbc.update("""
                INSERT INTO agr_agreement_approval (id, tenant_id, agreement_id, round_no, purpose,
                    revision_id, basis_version, instance_id, applicant_id)
                SELECT UNHEX(REPEAT('64', 16)), tenant_id, id, approval_round, 'CHANGE',
                    working_revision_id, version, approval_instance_id, approval_applicant_id
                FROM agr_agreement WHERE agreement_no = 'AGR-269'
                """);
    }

    /**
     * @param jdbc 正式表名可用的测试数据库连接
     * @return 按记录标识排序的六表数据，包含审计列和生成列
     */
    private Map<String, List<Map<String, Object>>> snapshot(JdbcTemplate jdbc) {
        var snapshot = new LinkedHashMap<String, List<Map<String, Object>>>();
        for (String table : TABLES) {
            snapshot.put(table, jdbc.queryForList("SELECT * FROM " + table + " ORDER BY id"));
        }
        return snapshot;
    }
}
