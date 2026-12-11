package dev.clearline;

import java.sql.DriverManager;
import java.sql.SQLException;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.testcontainers.postgresql.PostgreSQLContainer;
import static org.junit.jupiter.api.Assertions.*;

class LedgerContainerTest {
    @Test void commitRejectsAnEmptyJournalAndRollsItBack() throws Exception {
        try(var pg=new PostgreSQLContainer("postgres:18")) {
            pg.start();
            Flyway.configure().dataSource(pg.getJdbcUrl(),pg.getUsername(),pg.getPassword()).load().migrate();
            try(var c=DriverManager.getConnection(pg.getJdbcUrl(),pg.getUsername(),pg.getPassword());var s=c.createStatement()) {
                c.setAutoCommit(false);
                s.executeUpdate("insert into journal(txn_ref,leg) values(uuidv7(),'DEBIT')");
                assertThrows(SQLException.class,c::commit);
                c.rollback();
                try(var r=s.executeQuery("select count(*) from journal")) {r.next();assertEquals(0,r.getInt(1));}
            }
        }
    }
}
