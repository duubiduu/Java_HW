import com.sun.net.httpserver.HttpServer;
import java.io.*;
import java.net.InetSocketAddress;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

public class Demo {
    static Path createList() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicInteger requests = new AtomicInteger();
        server.setExecutor(Executors.newCachedThreadPool());
        server.createContext("/", exchange -> {
            String name = exchange.getRequestURI().getPath();
            try {
                if (name.equals("/missing.txt")) {
                    exchange.sendResponseHeaders(404, -1);
                    return;
                }
                if (name.equals("/retry.txt") && requests.getAndIncrement() % 2 == 0) {
                    exchange.sendResponseHeaders(503, -1);
                    return;
                }
                byte[] line = String.join("", Collections.nCopies(100, "Test file " + name + "\n")).getBytes();
                int count = name.equals("/slow.txt") ? 120 : 3 * name.length();
                exchange.sendResponseHeaders(200, (long) line.length * count);
                OutputStream out = exchange.getResponseBody();
                for (int i = 0; i < count; i++) {
                    out.write(line);
                    out.flush();
                    Thread.sleep(100);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                exchange.close();
            }
        });
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        Path list = Files.createTempFile("demo-", ".txt");
        list.toFile().deleteOnExit();
        String[] names = {"slow", "example", "syntax", "classes", "exceptions",
                "streams", "lists", "maps", "threads", "collections",
                "retry", "missing", "generics", "arrays", "files",
                "lambdas", "annotations", "reflection", "methods", "interfaces"};
        List<String> urls = new ArrayList<>();
        for (String name : names) {
            urls.add(base + "/" + name + ".txt");
        }
        Files.write(list, urls);
        server.start();
        return list;
    }
}
