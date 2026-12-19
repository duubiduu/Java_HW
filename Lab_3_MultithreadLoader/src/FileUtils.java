import java.io.IOException;
import java.net.URI;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;

public class FileUtils {
    public static List<String> readUrls(Path path) throws IOException {
        List<String> urls = new ArrayList<>();
        for (String line : Files.readAllLines(path)) {
            String url = line.replace("\uFEFF", "").trim();
            if (!url.isEmpty()) urls.add(url);
        }
        return urls;
    }

    public static String getName(String url, int number) {
        String name = "";
        try {
            String path = URI.create(url).getPath();
            if (path != null) name = path.substring(path.lastIndexOf('/') + 1);
        } catch (IllegalArgumentException ignored) {
        }
        name = name.replaceAll("[^\\p{L}\\p{N}._-]", "_").replaceAll("\\.+$", "");
        if (name.isEmpty()) name = "file";
        if (name.length() > 100) name = name.substring(name.length() - 100);
        return number + "_" + name;
    }

    public static String writeReport(DownloadManager manager) throws IOException {
        int ok = 0;
        int cancelled = 0;
        List<String> lines = new ArrayList<>();
        for (DownloadTask task : manager.tasks) {
            if (task.status.equals("Готово")) ok++;
            if (task.status.equals("Отменено")) cancelled++;
            lines.add(task.url);
            lines.add(task.fileName + " | " + task.status + " | попыток: " + task.attempt
                    + " | получено байт: " + task.downloaded);
            lines.add("");
        }
        int total = manager.tasks.size();
        lines.add(0, "");
        String summary = "Всего: " + total + "   Скачано: " + ok + "   Отменено: " + cancelled
                + "   Ошибок: " + (total - ok - cancelled);
        lines.add(0, summary);
        Files.write(manager.getFolder().resolve("report.txt"), lines);
        return summary;
    }
}
