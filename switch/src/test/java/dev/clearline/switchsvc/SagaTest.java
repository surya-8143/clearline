package dev.clearline.switchsvc;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class SagaTest {
    @ParameterizedTest
    @CsvSource({
        "RECEIVED,START,0,false,DEBIT_PENDING",
        "DEBIT_PENDING,DECLINED,0,false,DECLINED", "DEBIT_PENDING,APPLIED,0,false,CREDIT_PENDING",
        "DEBIT_PENDING,UNKNOWN,0,false,DEBIT_PENDING", "DEBIT_PENDING,UNKNOWN,2,false,DEBIT_UNKNOWN",
        "DEBIT_UNKNOWN,APPLIED,0,false,CREDIT_PENDING", "DEBIT_UNKNOWN,VOIDED,0,false,DECLINED",
        "CREDIT_PENDING,APPLIED,0,false,COMPLETED", "CREDIT_PENDING,DECLINED,0,false,REVERSAL_PENDING",
        "CREDIT_PENDING,UNKNOWN,2,false,CREDIT_UNKNOWN", "CREDIT_UNKNOWN,UNKNOWN,2,false,CREDIT_UNKNOWN",
        "CREDIT_UNKNOWN,UNKNOWN,2,true,MANUAL_REVIEW", "CREDIT_UNKNOWN,APPLIED,2,true,COMPLETED",
        "CREDIT_UNKNOWN,VOIDED,2,false,REVERSAL_PENDING",
        "REVERSAL_PENDING,UNKNOWN,3,true,REVERSAL_PENDING", "REVERSAL_PENDING,APPLIED,2,false,REVERSED"
    })
    void followsTransitionTable(String state,String outcome,int failures,boolean expired,String expected) {
        assertEquals(expected,Saga.step(state,outcome,null,failures,expired).state());
    }
}
