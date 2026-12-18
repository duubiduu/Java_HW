import java.io.*;
import java.net.*;
import java.nio.file.*;

public class DownloadTask implements Runnable {
    public static final int MAX_ATTEMPTS = 3;

    final String url;
    final String fileName;
    private final Path file;

    volatile String status = "В очереди";
    volatile long downloaded;
    volatile long size = -1;
    volatile int attempt;
    private volatile boolean cancelled;
    private volatile boolean finished;
    private Thread worker;

    public DownloadTask(String url, Path file) {
        this.url = url;
        this.file = file;
        fileName = file.getFileName().toString();
    }

    public boolean canCancel() {
        return !finished && !cancelled;
    }

    public synchronized void cancel() {
        if (!canCancel()) return;
        cancelled = true;
        status = "Отменено";
        if (worker != null) worker.interrupt();
    }

    private synchronized void setStatus(String text) {
        if (!cancelled) status = text;
    }

    @Override
    public void run() {
        synchronized (this) {
            if (cancelled) return;
            worker = Thread.currentThread();
        }
        Path part = file.resolveSibling(fileName + ".part");
        try {
            URL address = URI.create(url).toURL();
            if (!(address.getProtocol().equals("http") || address.getProtocol().equals("https"))
                    || address.getHost().isEmpty() || address.getPort() > 65535) {
                throw new MalformedURLException();
            }
            download(address, part);
        } catch (IllegalArgumentException | MalformedURLException e) {
            setStatus("Неверный URL");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            try {
                Files.deleteIfExists(part);
            } catch (IOException e) {
                setStatus("Не удалось удалить .part");
            }
            synchronized (this) {
                finished = true;
                worker = null;
            }
        }
    }

    private void download(URL address, Path part) throws InterruptedException {
        for (int i = 1; i <= MAX_ATTEMPTS && !cancelled; i++) {
            attempt = i;
            downloaded = 0;
            size = -1;
            setStatus("Загрузка");
            try {
                int code = copyFile(address, part);
                if (cancelled) return;
                if (code == 200) {
                    synchronized (this) {
                        if (cancelled) return;
                        Files.move(part, file);
                        status = "Готово";
                        finished = true;
                    }
                    return;
                }
                if (code != 408 && code != 429 && code != 500 && code != 502
                        && code != 503 && code != 504) {
                    setStatus("Ошибка HTTP " + code);
                    return;
                }
                throw new IOException("HTTP " + code);
            } catch (FileSystemException e) {
                setStatus("Ошибка записи: " + e.getMessage());
                return;
            } catch (IOException e) {
                if (cancelled) return;
                if (i == MAX_ATTEMPTS) {
                    setStatus("Ошибка: " + e.getMessage());
                    return;
                }
                setStatus("Повтор через 2 с: " + e.getMessage());
                Thread.sleep(2000);
            }
        }
    }

    private int copyFile(URL address, Path part) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) address.openConnection();
        connection.setConnectTimeout(8000);
        connection.setReadTimeout(5000);
        try {
            int code = connection.getResponseCode();
            if (code != 200) return code;
            size = connection.getContentLengthLong();
            try (InputStream in = connection.getInputStream();
                 OutputStream out = Files.newOutputStream(part)) {
                byte[] buffer = new byte[16384];
                int count;
                while (!cancelled && (count = in.read(buffer)) != -1) {
                    out.write(buffer, 0, count);
                    downloaded += count;
                }
            }
            if (!cancelled && size >= 0 && downloaded != size) {
                throw new IOException("Файл получен не полностью");
            }
            return code;
        } finally {
            connection.disconnect();
        }
    }
}
