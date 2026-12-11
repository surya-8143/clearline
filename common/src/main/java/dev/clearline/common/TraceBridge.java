package dev.clearline.common;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.context.propagation.TextMapGetter;
import java.util.Map;
import java.util.function.Supplier;

/** Reconnect background and outbox work to the HTTP trace after a durable handoff. */
public final class TraceBridge {
    private TraceBridge() {}
    public static String current() {
        var sc = Span.current().getSpanContext();
        return sc.isValid() ? "00-"+sc.getTraceId()+"-"+sc.getSpanId()+"-"+sc.getTraceFlags().asHex() : "";
    }
    private static final TextMapGetter<Map<String,String>> HEADERS = new TextMapGetter<>() {
        public Iterable<String> keys(Map<String,String> carrier) { return carrier.keySet(); }
        public String get(Map<String,String> carrier,String key) { return carrier.get(key); }
    };
    public static <T> T within(String name, String parent, String paymentId, Supplier<T> operation) {
        Context context=parent==null || parent.isBlank() ? Context.current() :
            W3CTraceContextPropagator.getInstance().extract(Context.root(),Map.of("traceparent",parent),HEADERS);
        var span=GlobalOpenTelemetry.getTracer("clearline").spanBuilder(name).setParent(context)
                .setAttribute("payment.id",paymentId).startSpan();
        try(Scope ignored=span.makeCurrent()) { return operation.get(); }
        catch(RuntimeException error){span.recordException(error); throw error;}
        finally{span.end();}
    }
}
