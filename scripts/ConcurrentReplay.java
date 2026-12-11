import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Release 1,000 virtual-thread submissions for one client reference and one idempotency key. */
class ConcurrentReplay {
    public static void main(String[] args) throws Exception {
        var uri = URI.create(args[0] + "/v1/payments");
        var key = UUID.randomUUID().toString();
        var body = """
                {"clientReference":"%s","payer":{"bank":"ALPHA","accountId":"%s"},"payee":{"bank":"BETA","accountId":"%s"},"currency":"USD","amountMinor":37}
                """.formatted(key, UUID.fromString(args[1]), UUID.fromString(args[2])).strip();
        var utf8 = StandardCharsets.UTF_8;
        var timestamp = Instant.now().toString();
        var hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body.getBytes(utf8)));
        var mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(System.getenv("CLIENT_SECRET").getBytes(utf8), "HmacSHA256"));
        var signed = String.join("\n", "POST", uri.getPath(), timestamp, hash);
        var request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(90))
                .header("Idempotency-Key",key).header("X-Client-Id","demo-psp")
                .header("Content-Type","application/json").header("Prefer","wait=0")
                .header("X-Timestamp",timestamp).header("X-Signature",Base64.getEncoder().encodeToString(mac.doFinal(signed.getBytes(utf8))))
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        var id = Pattern.compile("\"paymentId\"\\s*:\\s*\"([a-f0-9-]{36})\"");
        int count = 1000;
        var ready = new CountDownLatch(count);
        var start = new CountDownLatch(1);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor();
             var client = HttpClient.newBuilder().executor(executor).version(HttpClient.Version.HTTP_1_1)
                       .connectTimeout(Duration.ofSeconds(30)).build()) {
            var requests = new ArrayList<Future<UUID>>(count);
            for (int i = 0; i < count; i++) {
                requests.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    var response = client.send(request,HttpResponse.BodyHandlers.ofString());
                    var matcher = id.matcher(response.body());
                    if (response.statusCode() / 100 != 2 || !matcher.find())
                        throw new IllegalStateException("Unexpected HTTP response " + response.statusCode());
                    return UUID.fromString(matcher.group(1));
                }));
            }
            ready.await();
            start.countDown();
            var ids = new HashSet<UUID>();
            for (var result : requests) ids.add(result.get());
            if (ids.size() != 1) throw new IllegalStateException("Distinct payment IDs: " + ids.size());
            System.out.println(ids.iterator().next());
        }
    }
}
