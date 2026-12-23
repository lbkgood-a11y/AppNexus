package com.appnexus.supplychain.project.adapter.integration.project;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** 验证 TradeProject 唯一声明与全量字段模型 XML 加载完整性。 */
class TradeProjectDeclarationTest {

    @Test
    void loadsNonEmptyFieldModelAndMatchesAllDeclaredOperations() {
        var declaration = new TradeProjectDeclaration(() -> null);
        var descriptor = declaration.descriptor();
        assertEquals("TradeProject", descriptor.objectType());
        assertEquals("supply-chain-project", descriptor.module());

        var model = declaration.fieldModel();
        assertTrue(model.isPresent(), "TradeProject 必须注册非空 fieldModel()");
        assertFalse(model.get().fields().isEmpty(), "字段清单不得为空");
        assertTrue(model.get().fields().containsKey("pur.detailCategory"));
        assertTrue(model.get().fields().containsKey("sale.linkedPurLineKey"));
        assertTrue(model.get().fields().containsKey("rev.report1Currency"));
        assertTrue(model.get().fields().containsKey("rev.report2Rate"));

        var opCodes = descriptor.operations().stream().map(op -> op.operationCode()).toList();
        for (String expected : new String[] {
                "list", "create", "update", "delete", "copyPurLines", "reference",
                "submit", "change", "discardChange", "submitChange", "terminate", "complete", "reopen", "expire"}) {
            assertTrue(opCodes.contains(expected), "缺少操作声明: " + expected);
        }
        assertFalse(descriptor.codingFields().isEmpty());
        assertEquals("projectNo", descriptor.codingFields().get(0).field());
    }
}
