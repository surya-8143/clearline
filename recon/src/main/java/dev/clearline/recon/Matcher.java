package dev.clearline.recon;

import java.math.BigInteger;
import java.time.*;
import java.util.*;

final class Matcher {
    record Payment(UUID txnRef,String status,String payerBank,String payeeBank,UUID payerAccount,UUID payeeAccount,
                   long amountMinor,String currency,Instant createdAt) {}
    record Line(UUID txnRef,String leg,UUID accountId,long amountMinor,String direction,Instant postedAt) {}
    record Key(UUID ref,String bank,String leg) {}
    record Expected(UUID account,long amount) {}
    record Finding(UUID txnRef,String bank,String leg,String kind,String detail) {}
    record Result(LocalDate date,int payments,Map<String,BigInteger> netMinor,List<Finding> breaks) {}
    static LocalDate day(Instant time){ return LocalDate.ofInstant(time,ZoneOffset.UTC); }

    static Result check(LocalDate date, Instant now, Map<UUID,Payment> payments, Map<Key,Line> lines) {
        List<Finding> issues=new ArrayList<>();
        Map<String,BigInteger> positions=new TreeMap<>(Map.of("ALPHA",BigInteger.ZERO,"BETA",BigInteger.ZERO));
        Map<Key,Expected> expected=new HashMap<>();
        int count=0;
        for(var p:payments.values()) {
            if(!day(p.createdAt()).equals(date)) continue;
            count++;
            if(Set.of("COMPLETED","REVERSED").contains(p.status())) {
                expected.put(new Key(p.txnRef(),p.payerBank(),"DEBIT"),new Expected(p.payerAccount(),p.amountMinor()));
                boolean reversed=p.status().equals("REVERSED");
                expected.put(new Key(p.txnRef(),reversed?p.payerBank():p.payeeBank(),reversed?"DEBIT_REVERSAL":"CREDIT"),
                        new Expected(reversed?p.payerAccount():p.payeeAccount(),p.amountMinor()));
            } else if(!p.status().equals("DECLINED") && p.createdAt().plusSeconds(900).isBefore(now))
                issues.add(new Finding(p.txnRef(),"","","STUCK",p.status()));
        }
        for(var e:lines.entrySet()) {
            var k=e.getKey(); var l=e.getValue(); var p=payments.get(k.ref());
            boolean postedToday=day(l.postedAt()).equals(date);
            if(postedToday) positions.merge(k.bank(),BigInteger.valueOf(l.amountMinor()).multiply(
                    BigInteger.valueOf(k.leg().equals("DEBIT")?1:-1)),BigInteger::add);
            if(p==null) { if(postedToday) issues.add(finding(k,"ORPHAN_AT_BANK","No switch record")); continue; }
            if(!day(p.createdAt()).equals(date)) continue;
            var wanted=expected.remove(k);
            if(wanted==null) {
                if(Set.of("COMPLETED","DECLINED","REVERSED").contains(p.status()))
                    issues.add(finding(k,"UNEXPECTED_AT_BANK",p.status()));
            } else if(wanted.amount()!=l.amountMinor() || !wanted.account().equals(l.accountId()))
                issues.add(finding(k,"AMOUNT_MISMATCH","Amount or account differs"));
            else if(!postedToday) issues.add(finding(k,"TIMING","Posted on "+day(l.postedAt())));
        }
        expected.forEach((k,value)->issues.add(finding(k,"MISSING_AT_BANK","Expected "+value.amount()+" minor units")));
        issues.sort(Comparator.comparing(Finding::txnRef).thenComparing(Finding::bank).thenComparing(Finding::leg));
        return new Result(date,count,positions,issues);
    }
    private static Finding finding(Key k,String type,String detail){return new Finding(k.ref(),k.bank(),k.leg(),type,detail);}
}
