import java.io.IOException;
import java.nio.file.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;

public class DownloadManager {
    final List<DownloadTask> tasks = new ArrayList<>();
    private ExecutorService pool;
    private final Path folder;

    public DownloadManager(List<String> urls, Path destination) throws IOException {
        String time = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss-SSS"));
        Files.createDirectories(destination);
        folder = Files.createDirectory(destination.resolve(time));
        for (int i = 0; i < urls.size(); i++) {
            String url = urls.get(i);
            String name = FileUtils.getName(url, i + 1);
            tasks.add(new DownloadTask(url, folder.resolve(name)));
        }
    }

    public void start(int limit) {
        pool = Executors.newFixedThreadPool(limit);
        for (DownloadTask task : tasks) {
            pool.execute(task);
        }
        pool.shutdown();
    }

    public boolean isFinished() {
        return pool != null && pool.isTerminated();
    }

    public Path getFolder() {
        return folder;
    }
}
