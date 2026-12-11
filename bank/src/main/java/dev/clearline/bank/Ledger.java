package dev.clearline.bank;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/internal/v1")
class Ledger {
    record Seed(long amountMinor) {}
    record Transfer(UUID accountId, long amountMinor, String currency) {}
    record Result(String status, String declineCode) {}
    record Account(UUID id, long balanceMinor, boolean active) {}
    record Attempt(UUID accountId, Long amountMinor, String currency, String status, String declineCode) {}

    @org.springframework.beans.factory.annotation.Value("${CLEARING_SHARDS:1}") private int shardCount;
    private final JdbcClient db;
    Ledger(JdbcClient db) { this.db = db; }

    @PostMapping("/accounts")
    @Transactional
    Account seed(@RequestBody Seed seed) {
        if (seed.amountMinor() <= 0) throw invalid("Positive amount required");
        UUID id = db.sql("insert into account(kind) values ('CUSTOMER') returning id").query(UUID.class).single();
        post(UUID.randomUUID(), "SEED", internal("MINT"), id, seed.amountMinor());
        return account(id);
    }

    @GetMapping("/accounts/{id}")
    Account account(@PathVariable UUID id) {
        return db.sql("select id, balance_minor, active from account where id=? and kind='CUSTOMER'")
                .param(id).query(Account.class).optional().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    @PostMapping("/transfers/{ref}/{operation:debit|credit}")
    @Transactional
    Result apply(@PathVariable UUID ref, @PathVariable String operation, @RequestBody Transfer request) {
        return transfer(ref, operation.toUpperCase(java.util.Locale.ROOT), request);
    }

    @PostMapping("/transfers/{ref}/debit/reverse")
    @Transactional
    Result reverse(@PathVariable UUID ref, @RequestBody Transfer request) {
        return transfer(ref, "DEBIT_REVERSAL", request);
    }

    private Result transfer(UUID ref, String leg, Transfer request) {
        if (request.accountId() == null || request.amountMinor() <= 0 || request.currency() == null)
            throw invalid("Invalid transfer");
        int inserted = db.sql("""
                insert into attempt(txn_ref,leg,account_id,amount_minor,currency,status)
                values (?,?,?,?,?,'PENDING') on conflict do nothing
                """).params(ref,leg,request.accountId(),request.amountMinor(),request.currency()).update();
        if (inserted == 0) {
            Attempt prior = attempt(ref, leg);
            if (!prior.status().equals("VOIDED") && !matches(prior, request))
                throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "IDEMPOTENCY_PAYLOAD_MISMATCH");
            return new Result(prior.status(), prior.declineCode());
        }

        String decline = null;
        boolean reversal = leg.equals("DEBIT_REVERSAL");
        if (reversal) {
            var debit = db.sql("select account_id,amount_minor,currency,status,decline_code from attempt where txn_ref=? and leg='DEBIT'")
                    .param(ref).query(Attempt.class).optional();
            if (debit.isEmpty() || !debit.get().status().equals("APPLIED") || !matches(debit.get(),request))
                decline = "NO_APPLIED_DEBIT";
        }
        var account = db.sql("select id,balance_minor,active from account where id=? and kind='CUSTOMER' for update")
                .param(request.accountId()).query(Account.class).optional();
        if (decline == null) {
            if (!"USD".equals(request.currency())) decline = "CURRENCY_MISMATCH";
            else if (account.isEmpty()) decline = "ACCOUNT_NOT_FOUND";
            else if (!reversal && !account.get().active()) decline = "ACCOUNT_INACTIVE";
            else if (leg.equals("DEBIT") && account.get().balanceMinor() < request.amountMinor()) decline = "INSUFFICIENT_FUNDS";
        }
        String status = decline == null ? "APPLIED" : "DECLINED";
        if (decline == null) {
            int shard=Math.floorMod(ref.hashCode(),Math.clamp(shardCount,1,16));
            UUID clearing = reversal ? db.sql("""
                    select p.account_id from posting p join account a on a.id=p.account_id join journal j on j.id=p.journal_id
                    where j.txn_ref=? and j.leg='DEBIT' and a.kind='CLEARING'
                    """).param(ref).query(UUID.class).single()
                    : db.sql("select id from account where kind='CLEARING' and shard=?").param(shard).query(UUID.class).single();
            boolean debit = leg.equals("DEBIT");
            post(ref, leg, debit ? request.accountId() : clearing, debit ? clearing : request.accountId(), request.amountMinor());
        }
        db.sql("update attempt set status=:s, decline_code=:d where txn_ref=:r and leg=:l")
                .param("s", status).param("d", decline, java.sql.Types.VARCHAR).param("r", ref).param("l",leg).update();
        return new Result(status, decline);
    }

    @PostMapping("/transfers/{ref}/{leg:debit|credit}/resolve")
    @Transactional
    Result resolve(@PathVariable UUID ref, @PathVariable String leg) {
        String name = leg.toUpperCase(java.util.Locale.ROOT);
        db.sql("insert into attempt(txn_ref,leg,status) values (?,?,'VOIDED') on conflict do nothing")
                .params(ref,name).update();
        Attempt result = attempt(ref,name);
        return new Result(result.status(),result.declineCode());
    }

    @GetMapping(value="/transfers/{ref}/attempts/{leg:DEBIT|CREDIT|DEBIT_REVERSAL}",produces="text/plain")
    String attemptState(@PathVariable UUID ref,@PathVariable String leg) {
        return db.sql("select status from attempt where txn_ref=? and leg=?").params(ref,leg).query(String.class).optional().orElse("NOT_FOUND");
    }
    @GetMapping("/transfers/{ref}")
    List<Map<String,Object>> entries(@PathVariable UUID ref) {
        return db.sql("""
                select j.leg,p.account_id,abs(p.delta_minor) as amount_minor
                from journal j join posting p on j.id=p.journal_id join account a on a.id=p.account_id
                where j.txn_ref=? and a.kind='CUSTOMER' order by j.recorded_at
                """).param(ref).query().listOfRows();
    }

    private static boolean matches(Attempt old, Transfer incoming) {
        return incoming.accountId().equals(old.accountId()) && old.amountMinor() == incoming.amountMinor()
                && incoming.currency().equals(old.currency());
    }
    private Attempt attempt(UUID ref,String leg) {
        return db.sql("select account_id,amount_minor,currency,status,decline_code from attempt where txn_ref=? and leg=?")
                .params(ref,leg).query(Attempt.class).single();
    }
    private UUID internal(String kind) {
        return db.sql("select id from account where kind=?").param(kind).query(UUID.class).single();
    }
    private void post(UUID ref,String leg,UUID debit,UUID credit,long amount) {
        UUID entry = db.sql("insert into journal(txn_ref,leg) values (?,?) returning id").params(ref,leg).query(UUID.class).single();
        db.sql("update account set balance_minor=balance_minor-? where id=?").params(amount,debit).update();
        db.sql("update account set balance_minor=balance_minor+? where id=?").params(amount,credit).update();
        db.sql("insert into posting values (?,?,?),(?,?,?)").params(entry,debit,-amount,entry,credit,amount).update();
    }
    private static ResponseStatusException invalid(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST,message);
    }
}
