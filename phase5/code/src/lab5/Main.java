package lab5;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class Main {
    private Main() {
    }

    public static void main(String[] args) throws Exception {
        String dataDir = System.getenv("DATA_DIR");
        if (dataDir == null || dataDir.isEmpty()) {
            dataDir = "/data";
        }
        int port = 8080;
        String portText = System.getenv("PORT");
        if (portText != null && !portText.isEmpty()) {
            try {
                port = Integer.parseInt(portText.trim());
            } catch (NumberFormatException ignored) {
                port = 8080;
            }
        }
        String bootstrapToken = System.getenv("COURSE_BOOTSTRAP_TOKEN");
        if (bootstrapToken == null) {
            bootstrapToken = "";
        }

        Store store = new Store(dataDir);
        store.initialize();
        ApiServer api = new ApiServer(store, bootstrapToken);

        HttpServer server = HttpServer.create(new InetSocketAddress("0.0.0.0", port), 128);
        ExecutorService executor = Executors.newFixedThreadPool(32);
        server.setExecutor(executor);
        server.createContext("/", api);
        server.start();
        System.out.println("listening on 0.0.0.0:" + port + " (project=events)");
        System.out.flush();

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            server.stop(0);
            executor.shutdownNow();
        }));
    }
}
