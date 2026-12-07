package dev.clearline.switchsvc;

final class Saga {
    record Decision(String state,String reason) {}
    static Decision step(String state,String result,String reason,int failures,boolean expired) {
        boolean applied="APPLIED".equals(result);
        boolean known=applied || "VOIDED".equals(result) || "DECLINED".equals(result);
        String next=switch(state) {
            case "RECEIVED" -> "DEBIT_PENDING";
            case "DEBIT_PENDING","CREDIT_PENDING" -> {
                boolean debit=state.equals("DEBIT_PENDING");
                if(applied) yield debit?"CREDIT_PENDING":"COMPLETED";
                if(known) yield debit?"DECLINED":"REVERSAL_PENDING";
                yield failures>=2 ? (debit?"DEBIT_UNKNOWN":"CREDIT_UNKNOWN") : state;
            }
            case "DEBIT_UNKNOWN","CREDIT_UNKNOWN" -> {
                boolean debit=state.equals("DEBIT_UNKNOWN");
                if(applied) yield debit?"CREDIT_PENDING":"COMPLETED";
                if(known) yield debit?"DECLINED":"REVERSAL_PENDING";
                yield expired?"MANUAL_REVIEW":state;
            }
            case "REVERSAL_PENDING" -> applied?"REVERSED":state;
            default -> throw new IllegalArgumentException("No work for "+state);
        };
        return new Decision(next,"VOIDED".equals(result) ? (state.startsWith("DEBIT")?"DEBIT_NOT_APPLIED":"CREDIT_NOT_APPLIED") : reason);
    }

    static boolean parked(String state) {
        return switch(state) {
            case "COMPLETED","DECLINED","REVERSED","MANUAL_REVIEW" -> true;
            default -> false;
        };
    }
}
