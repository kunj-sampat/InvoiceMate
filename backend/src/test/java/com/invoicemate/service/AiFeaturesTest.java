package com.invoicemate.service;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class AiFeaturesTest {

    @Test
    void receiptScannerParsesAmountGstAndCategoryWithFallback() {
        GrokAiService svc = new GrokAiService();
        ReflectionTestUtils.setField(svc, "grokApiKey", "");
        ReflectionTestUtils.setField(svc, "geminiApiKey", "");
        ReflectionTestUtils.setField(svc, "skipEnvFileLookup", true);

        String bill = "AMAZON WEB SERVICES INDIA\nCloud Hosting Invoice\nSubtotal: Rs 2000.00\nIGST: Rs 360.00\nTotal Paid via UPI: Rs 2360.00";
        Map<String, Object> out = svc.scanReceiptText(bill);

        assertEquals("Software", out.get("category"));
        assertEquals("UPI", out.get("paymentMethod"));
        assertEquals(2360.0, ((Number) out.get("amount")).doubleValue(), 0.01);
        assertEquals(360.0, ((Number) out.get("gstAmount")).doubleValue(), 0.01);
    }

    @Test
    void financialCopilotHeuristicRespondsWithRealMetricsAndActions() {
        GrokAiService svc = new GrokAiService();
        ReflectionTestUtils.setField(svc, "grokApiKey", "");
        ReflectionTestUtils.setField(svc, "geminiApiKey", "");
        ReflectionTestUtils.setField(svc, "skipEnvFileLookup", true);

        Map<String, Object> ctx = Map.of(
                "summary", Map.of(
                        "totalRevenue", 50000.0,
                        "totalPaid", 35000.0,
                        "totalOutstanding", 15000.0,
                        "totalExpenses", 10000.0,
                        "netProfit", 25000.0,
                        "overdueCount", 2L
                )
        );

        Map<String, Object> res = svc.answerFinancialCopilot("Who owes me overdue money?", List.of(), ctx);
        String ans = String.valueOf(res.get("answer"));
        assertTrue(ans.contains("15,000"));
        assertTrue(ans.contains("2 overdue"));
        assertFalse(((List<?>) res.get("actions")).isEmpty());
    }

    @Test
    void quickRiskScoreClassifiesOverdueVsHealthyClients() {
        GrokAiService svc = new GrokAiService();
        Map<String, Object> highRisk = svc.computeQuickRiskScore("Slow Client", List.of(
                Map.of("status", "OVERDUE", "grandTotal", 10000.0, "amountPaid", 0.0, "daysLate", 25L)
        ));
        assertEquals("HIGH", highRisk.get("riskLevel"));
        assertTrue(((Number) highRisk.get("riskScore")).intValue() >= 70);

        Map<String, Object> lowRisk = svc.computeQuickRiskScore("Good Client", List.of(
                Map.of("status", "PAID", "grandTotal", 10000.0, "amountPaid", 10000.0, "daysLate", 0L)
        ));
        assertEquals("LOW", lowRisk.get("riskLevel"));
        assertTrue(((Number) lowRisk.get("riskScore")).intValue() < 30);
    }

    @Test
    void rateLimitLockBlocksAllAiMethodsWithoutFallback() {
        GrokAiService svc = new GrokAiService();
        svc.triggerRateLimitLock(120, "Rate limit reached for model openai/gpt-oss-120b");

        Map<String, Object> status = svc.getRateLimitStatus();
        assertEquals(Boolean.TRUE, status.get("aiLocked"));
        assertTrue(((Number) status.get("retryAfterSeconds")).longValue() > 0);
        assertNotNull(status.get("resetAtDisplay"));

        GrokAiService.AiRateLimitException ex1 = assertThrows(
                GrokAiService.AiRateLimitException.class,
                () -> svc.answerFinancialCopilot("Who owes me?", List.of(), Map.of())
        );
        assertTrue(ex1.getMessage().contains("MateAI limit reached"));

        assertThrows(GrokAiService.AiRateLimitException.class, () -> svc.scanReceiptText("AWS Bill Rs 500"));
        assertThrows(GrokAiService.AiRateLimitException.class, () -> svc.analyzePaymentRisk("Client", List.of()));
        assertThrows(GrokAiService.AiRateLimitException.class, () -> svc.generateBusinessInsights(Map.of()));
        assertThrows(GrokAiService.AiRateLimitException.class, () -> svc.parseInvoicePrompt("Invoice for ACME 1000"));
        assertThrows(GrokAiService.AiRateLimitException.class, () -> svc.analyzeStockIntelligence(List.of(Map.of("id", 1L)), 10000.0));
    }

    @Test
    void stockIntelligenceEnrichesTotalsAndParsesPlannerAuditJson() throws Exception {
        GrokAiService svc = new GrokAiService();
        List<Map<String, Object>> items = List.of(
                Map.of("id", 1L, "name", "Steel Bottle", "capitalTiedUp", 4000.0, "marginPct", 35.0),
                Map.of("id", 2L, "name", "Office Chair", "capitalTiedUp", 12000.0, "marginPct", 15.0)
        );
        String aiJson = """
            {
              "budgetSummary": "Prioritize Steel Bottle within your ₹10,000 budget.",
              "restockPlan": [
                { "productId": 1, "name": "Steel Bottle", "priority": "HIGH", "recommendedQty": 20, "unitCost": 250.0, "estimatedSpend": 5000.0, "reason": "Urgent restock" }
              ],
              "capitalHealthSummary": "₹16,000 capital tied up; healthy 25% avg margin.",
              "slowMovers": [
                { "productId": 2, "name": "Office Chair", "issue": "Zero 60d sales", "recommendation": "Bundle with desk orders" }
              ],
              "marginAlerts": []
            }
            """;

        Map<String, Object> result = svc.parseStockIntelligenceJson(aiJson, items, 10000.0);
        assertEquals(16000.0, ((Number) result.get("totalCapitalTiedUp")).doubleValue(), 0.01);
        assertEquals(5000.0, ((Number) result.get("totalRecommendedSpend")).doubleValue(), 0.01);
        assertEquals(25.0, ((Number) result.get("avgMarginPct")).doubleValue(), 0.01);
        assertEquals(1, ((List<?>) result.get("restockPlan")).size());
        assertEquals(1, ((List<?>) result.get("slowMovers")).size());
    }
}
