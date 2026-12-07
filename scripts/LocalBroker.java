import java.io.IOException;

/** Shut down the local Kafka JVM cleanly when its Windows launcher closes the input pipe. */
class LocalBroker {
    public static void main(String[] args) throws Exception {
        Thread.ofPlatform().daemon().name("launcher-lifecycle").start(() -> {
            try {
                while (System.in.read() != -1) { /* Wait for the launcher. */ }
            } catch (IOException closed) {
                // The launcher can disappear without closing the pipe explicitly.
            }
            System.exit(0);
        });
        kafka.Kafka.main(args);
    }
}
