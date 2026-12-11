package dev.clearline.recon;
import java.util.*;
import java.time.*;
import java.math.BigInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.clearline.recon.Matcher.*;

class MatcherTest {
    final Instant time=Instant.parse("2026-12-07T09:00:00Z");
    final LocalDate date=day(time);
    final UUID id=UUID.randomUUID(),payer=UUID.randomUUID(),payee=UUID.randomUUID();
    Payment p(String state){return new Payment(id,state,"ALPHA","BETA",payer,payee,150,"USD",time);}
    final Key debit=new Key(id,"ALPHA","DEBIT"), credit=new Key(id,"BETA","CREDIT");
    Line row(Key k,long amount,Instant at){return new Line(id,k.leg(),k==debit?payer:payee,amount,k==debit?"CREDIT":"DEBIT",at);}
    Result test(String state,Map<Key,Line> lines){return check(date,time.plusSeconds(3600),Map.of(id,p(state)),lines);}
    @Test void cleanAndBalanced(){
        var r=test("COMPLETED",Map.of(debit,row(debit,150,time),credit,row(credit,150,time)));
        assertTrue(r.breaks().isEmpty());assertEquals(BigInteger.ZERO,r.netMinor().values().stream().reduce(BigInteger.ZERO,BigInteger::add));
    }
    @Test void missing(){assertEquals("MISSING_AT_BANK",test("COMPLETED",Map.of(debit,row(debit,150,time))).breaks().getFirst().kind());}
    @Test void unexpected(){assertEquals("UNEXPECTED_AT_BANK",test("DECLINED",Map.of(debit,row(debit,150,time))).breaks().getFirst().kind());}
    @Test void wrongAmount(){assertEquals("AMOUNT_MISMATCH",test("COMPLETED",Map.of(debit,row(debit,151,time),credit,row(credit,150,time))).breaks().getFirst().kind());}
    @Test void orphan(){assertEquals("ORPHAN_AT_BANK",check(date,time,Map.of(),Map.of(debit,row(debit,150,time))).breaks().getFirst().kind());}
    @Test void stuck(){assertEquals("STUCK",test("CREDIT_UNKNOWN",Map.of(debit,row(debit,150,time))).breaks().getFirst().kind());}
    @Test void midnight(){
        var r=test("COMPLETED",Map.of(debit,row(debit,150,time),credit,row(credit,150,time.plusSeconds(86400))));
        assertEquals("TIMING",r.breaks().getFirst().kind());assertEquals(BigInteger.valueOf(150),r.netMinor().get("ALPHA"));
    }
}
