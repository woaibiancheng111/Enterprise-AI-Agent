package com.shixi.tool;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 参数抽取的边界：抽得出就抽，抽不出返回空——绝不猜一个值让写操作继续。
 */
class ToolArgumentParserTest {

    private final TimeTools timeTools = mock(TimeTools.class);
    private final ToolArgumentParser parser = new ToolArgumentParser(timeTools);

    @Test
    void invalidCalendarDateDoesNotFallBackToRelativeDate() {
        assertTrue(parser.extractStartDate("明天 2026-02-29 请假").isEmpty());
        assertTrue(parser.extractDate("2026年4月31日").isEmpty());
        assertEquals("2028-02-29", parser.extractDate("2028年2月29日").orElseThrow());
        verifyNoInteractions(timeTools);
    }

    @Test
    void rejectsInvalidQuantities() {
        assertTrue(parser.extractDays("0天").isEmpty());
        assertTrue(parser.extractDays("999999999999天").isEmpty());
        assertTrue(parser.extractAmount("9".repeat(400) + "元").isEmpty());
    }

    @Test
    void parsesIsoDate() {
        assertEquals("2026-05-12", parser.extractDate("我想从 2026-05-12 开始请假").orElseThrow());
    }

    @Test
    void parsesChineseDate() {
        assertEquals("2026-05-12", parser.extractDate("我想从2026年5月12日开始请3天年假").orElseThrow());
        assertEquals("2026-05-01", parser.extractDate("2026年5月1号").orElseThrow());
    }

    @Test
    void resolvesRelativeDatesAgainstTimeTool() {
        when(timeTools.getCurrentDate()).thenReturn("2026-05-08");

        assertEquals("2026-05-08", parser.extractStartDate("我今天请假").orElseThrow());
        assertEquals("2026-05-09", parser.extractStartDate("我明天请 1 天年假").orElseThrow());
        assertEquals("2026-05-10", parser.extractStartDate("我后天请 1 天年假").orElseThrow());
    }

    @Test
    void absoluteDateWinsOverRelativeWordAndSkipsTheClock() {
        assertEquals("2026-05-12", parser.extractStartDate("今天先记一下，我 2026-05-12 请假").orElseThrow());
        assertFalse(parser.usesRelativeDate("今天先记一下，我 2026-05-12 请假"));
        verifyNoInteractions(timeTools);
    }

    @Test
    void returnsEmptyWhenNoDatePresent() {
        when(timeTools.getCurrentDate()).thenReturn("2026-05-08");
        assertTrue(parser.extractStartDate("给我请 3 天").isEmpty());
    }

    @Test
    void parsesArabicAndChineseDays() {
        assertEquals(3, parser.extractDays("请 3 天年假").orElseThrow());
        assertEquals(3, parser.extractDays("请三天年假").orElseThrow());
        assertEquals(2, parser.extractDays("请两天事假").orElseThrow());
        assertEquals(10, parser.extractDays("请十天婚假").orElseThrow());
        assertTrue(parser.extractDays("我要请假").isEmpty());
    }

    @Test
    void parsesAmountOnlyWithCurrencyUnit() {
        assertEquals(80.0, parser.extractAmount("申请交通费报销 80 元").orElseThrow());
        assertEquals(12.5, parser.extractAmount("金额 12.5 元").orElseThrow());
        assertTrue(parser.extractAmount("帮员工 E001 申请交通费报销").isEmpty());
        // 没有单位的数字不能当金额，否则 3 天会被解析成 3 元
        assertTrue(parser.extractAmount("请 3 天年假").isEmpty());
    }

    @Test
    void extractsApplicationIdsCaseInsensitively() {
        assertEquals("L0001", parser.extractLeaveApplicationId("查询 l0001 申请状态").orElseThrow());
        assertEquals("R0002", parser.extractReimbursementApplicationId("R0002 到哪一步了").orElseThrow());
        assertTrue(parser.extractLeaveApplicationId("查询 R0002").isEmpty());
        assertEquals("LABCDEF012345", parser.extractLeaveApplicationId("查labcdef012345的进度").orElseThrow());
        assertEquals("R123456789ABC", parser.extractReimbursementApplicationId("报销单r123456789abc进度").orElseThrow());
        assertFalse(ToolArgumentParser.hasApplicationId("查询 L12345 或 R123456789ABC9"));
        assertFalse(ToolArgumentParser.hasApplicationId("查询 XR0002"));
    }

    @Test
    void detectsLeaveTypeOnlyWhenStated() {
        assertEquals("SICK", parser.detectLeaveType("我要请病假").orElseThrow());
        assertEquals("MARRIAGE", parser.detectLeaveType("申请婚假").orElseThrow());
        assertEquals("ANNUAL", parser.detectLeaveType("我要请 3 天年假").orElseThrow());
        // 类型决定扣哪个余额池，没说就不能猜成年假
        assertTrue(parser.detectLeaveType("我要请假").isEmpty());
    }

    @Test
    void reimbursementTypeKeepsOtherAsFallback() {
        // 报销类型不参与余额扣减，猜错只是分类不准，可以在审批环节纠正
        assertEquals("TRANSPORT", parser.detectReimbursementType("打车费报销"));
        assertEquals("TRAVEL", parser.detectReimbursementType("出差差旅费"));
        assertEquals("OTHER", parser.detectReimbursementType("报销一下"));
    }

    @Test
    void extractsExpensePurposeAndRejectsBareTypeOrLegacyText() {
        assertEquals("12月交通费", parser.extractReimbursementPurpose("报销12月交通费80元").orElseThrow());
        assertEquals("加班打车", parser.extractReimbursementPurpose("申请交通费报销 80 元，说明：加班打车").orElseThrow());
        assertTrue(parser.extractReimbursementPurpose("帮我申请交通费报销 80 元").isEmpty());
        assertTrue(parser.extractReimbursementPurpose("说明：由智能工具调用根据用户描述创建").isEmpty());
        assertTrue(parser.prepareApplication("applyReimbursement", "我想申请交通费报销 80 元")
                instanceof ToolArgumentParser.Incomplete);
        var draft = (ToolArgumentParser.Reimbursement) parser.prepareApplication(
                "applyReimbursement", "我想申请交通费报销 80 元，说明：12月交通费");
        assertEquals("12月交通费", draft.description());
    }

    @Test
    void reportsWhetherRelativeDateWasUsed() {
        assertTrue(parser.usesRelativeDate("我明天请假"));
        assertFalse(parser.usesRelativeDate("我 2026-05-12 请假"));
    }

    @Test
    void computesInclusiveEndDate() {
        assertEquals("2026-05-14", parser.endDateOf("2026-05-12", 3));
        assertEquals("2026-05-12", parser.endDateOf("2026-05-12", 1));
    }
}
