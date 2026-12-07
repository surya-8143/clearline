package dev.clearline.switchsvc;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SagaModelTest {
    @Test
    void seededDeliveryFailuresPreserveTerminalOutcomes() {
        for (int seed = 0; seed < 1000; seed++) {
            Random random = new Random(seed);
            Map<String,String> bank = new HashMap<>();
            String state = "RECEIVED";
            int retries = 0;
            for (int step = 0; step < 100 && !Saga.parked(state); step++) {
                String reply = "START";
                if (!state.equals("RECEIVED")) {
                    String leg = state.startsWith("DEBIT") ? "debit"
                            : state.startsWith("CREDIT") ? "credit" : "reverse";
                    if (leg.equals("reverse")) {
                        assertEquals("APPLIED", bank.get("debit"), "seed "+seed);
                        assertNotEquals("APPLIED", bank.get("credit"), "seed "+seed);
                    }
                    boolean networkRecovered = step >= 50;
                    boolean delivered = networkRecovered || random.nextBoolean();
                    boolean acknowledged = networkRecovered || random.nextBoolean();
                    if (delivered) {
                        if (state.endsWith("UNKNOWN")) {
                            bank.putIfAbsent(leg, "VOIDED");
                        } else {
                            bank.computeIfAbsent(leg, ignored ->
                                    leg.equals("reverse") || random.nextInt(5) != 0 ? "APPLIED" : "DECLINED");
                        }
                    }
                    reply = delivered && acknowledged ? bank.get(leg) : "UNKNOWN";
                }
                String next = Saga.step(state, reply, null, retries, false).state();
                retries = next.equals(state) ? retries + 1 : 0;
                state = next;
            }
            String evidence = "seed "+seed+" outcomes "+bank;
            switch (state) {
                case "COMPLETED" -> {
                    assertEquals("APPLIED", bank.get("debit"), evidence);
                    assertEquals("APPLIED", bank.get("credit"), evidence);
                    assertNull(bank.get("reverse"), evidence);
                }
                case "REVERSED" -> {
                    assertEquals("APPLIED", bank.get("debit"), evidence);
                    assertEquals("APPLIED", bank.get("reverse"), evidence);
                    assertNotEquals("APPLIED", bank.get("credit"), evidence);
                }
                case "DECLINED" -> {
                    assertNotEquals("APPLIED", bank.get("debit"), evidence);
                    assertNull(bank.get("credit"), evidence);
                    assertNull(bank.get("reverse"), evidence);
                }
                default -> fail("Did not finish after the network recovered: "+evidence);
            }
        }
    }
}
