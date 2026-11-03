import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;


public class DataEngine {
    private static final int TABLE_SIZE = 19997;
    private static final int KEY_LEN = 25;
    private static final int KEY_BYTES = KEY_LEN * 2;
    private static final int ENTRY_SIZE = KEY_BYTES + Long.BYTES; // 58

    private static final String EMPTY_KEY = "_".repeat(KEY_LEN);
    private static final String DELETED_KEY = "*".repeat(KEY_LEN);
    private static final long NOT_FOUND = -1;
    private static final long DUPLICATE = -2;
    private static final Locale RU = Locale.forLanguageTag("ru-RU");

    private final File dataFile;
    private final File hashFile;

    public DataEngine(String dbName) {
        if (dbName == null || dbName.isBlank()) {
            throw new IllegalArgumentException("Имя базы данных не может быть пустым!");
        }
        dataFile = new File(dbName + ".bin");
        hashFile = new File(dbName + ".hash");
        try {
            boolean fresh = !dataFile.exists();
            if (fresh) Files.createFile(dataFile.toPath());
            if (fresh || !hashFile.exists() || hashFile.length() == 0) resetIndex();
        } catch (IOException e) {
            throw new UncheckedIOException("Не удалось подготовить файлы БД", e);
        }
    }

    public boolean addRecord(Order order) {
        if (order == null) return false;
        String idKey = idKey(order.getId());
        String plateKey = plateKey(order.getCarPlate());

        try (RandomAccessFile data = new RandomAccessFile(dataFile, "rw");
             RandomAccessFile idx = new RandomAccessFile(hashFile, "rw")) {

            long idSlot = findSlot(idx, idKey, true);
            if (idSlot < 0) return false;
            long plateSlot = findSlot(idx, plateKey, true);
            if (plateSlot < 0) return false;

            long offset = data.length();
            writeEntry(idx, idSlot, idKey, offset);
            if (plateSlot == idSlot) plateSlot = findSlot(idx, plateKey, true);
            if (plateSlot < 0) {
                bury(idx, idSlot);
                return false;
            }

            data.seek(offset);
            order.writeTo(data);
            writeEntry(idx, plateSlot, plateKey, offset);
            return true;
        } catch (IOException e) {
            return fail(e);
        }
    }

    public Order findById(long id) {
        return findByKey(idKey(id));
    }

    public Order findByCarPlate(String plate) {
        if (plate == null || plate.isBlank()) return null;
        return findByKey(plateKey(plate));
    }

    public boolean deleteRecord(long id) {
        try (RandomAccessFile data = new RandomAccessFile(dataFile, "rw");
             RandomAccessFile idx = new RandomAccessFile(hashFile, "rw")) {

            long idSlot = findSlot(idx, idKey(id), false);
            if (idSlot == NOT_FOUND) return false;

            long offset = readOffset(idx, idSlot);
            Order order = readOrder(data, offset);
            order.markDeleted();
            data.seek(offset);
            order.writeTo(data);

            bury(idx, idSlot);
            long plateSlot = findSlot(idx, plateKey(order.getCarPlate()), false);
            if (plateSlot != NOT_FOUND) bury(idx, plateSlot);
            return true;
        } catch (IOException e) {
            return fail(e);
        }
    }

    public boolean updateRecord(Order updated) {
        try (RandomAccessFile data = new RandomAccessFile(dataFile, "rw");
             RandomAccessFile idx = new RandomAccessFile(hashFile, "rw")) {

            long idSlot = findSlot(idx, idKey(updated.getId()), false);
            if (idSlot == NOT_FOUND) return false;
            long offset = readOffset(idx, idSlot);

            String oldPlate = plateKey(readOrder(data, offset).getCarPlate());
            String newPlate = plateKey(updated.getCarPlate());
            if (!oldPlate.equals(newPlate)) {
                if (findSlot(idx, newPlate, false) != NOT_FOUND) return false;
                long oldSlot = findSlot(idx, oldPlate, false);
                if (oldSlot != NOT_FOUND) bury(idx, oldSlot);
                long newSlot = findSlot(idx, newPlate, true);
                if (newSlot < 0) return false;
                writeEntry(idx, newSlot, newPlate, offset);
            }

            data.seek(offset);
            updated.writeTo(data);
            return true;
        } catch (IOException e) {
            return fail(e);
        }
    }

    public List<Order> getAllActiveRecords() {
        List<Order> result = new ArrayList<>();
        try (RandomAccessFile data = new RandomAccessFile(dataFile, "r")) {
            long count = data.length() / Order.RECORD_SIZE;
            for (long i = 0; i < count; i++) {
                Order order = Order.readFrom(data);
                if (!order.isDeleted()) result.add(order);
            }
        } catch (IOException e) {
            fail(e);
        }
        return result;
    }

    public void clearDatabase() {
        try {
            Files.write(dataFile.toPath(), new byte[0]);
            resetIndex();
        } catch (IOException e) {
            fail(e);
        }
    }

    public boolean createBackup(String prefix) {
        return copy(dataFile, backupData(prefix)) && copy(hashFile, backupHash(prefix));
    }

    public boolean restoreFromBackup(String prefix) {
        File data = backupData(prefix);
        File hash = backupHash(prefix);
        if (!data.exists() || !hash.exists()) return false;
        return copy(data, dataFile) && copy(hash, hashFile);
    }

    public boolean exportToCsv(File file) {
        try (PrintWriter out = new PrintWriter(file, StandardCharsets.UTF_8)) {
            out.print('\uFEFF');
            out.println("№ Документа;Дата;Стоимость;ID Клиента;Госномер;ID Механика");
            for (Order o : getAllActiveRecords()) {
                out.println(String.format(RU, "%d;%s;%.2f;%s;%s;%d",
                        o.getId(), o.getDate(), o.getCost(), o.getClientId(), o.getCarPlate(), o.getMechanicId()));
            }
            return true;
        } catch (IOException e) {
            return fail(e);
        }
    }


    private static String idKey(long id) {
        return "ID:" + id;
    }

    private static String plateKey(String plate) {
        return "PL:" + plate.trim().toUpperCase();
    }

    private static int bucketOf(String key) {
        int hash = 5381;
        for (int i = 0; i < key.length(); i++) {
            hash = hash * 33 + key.charAt(i);
        }
        return Math.abs(hash % TABLE_SIZE);
    }

    private long findSlot(RandomAccessFile idx, String key, boolean forInsert) throws IOException {
        int home = bucketOf(key);
        int bucket = home;
        long firstFree = NOT_FOUND;

        do {
            long offset = (long) bucket * ENTRY_SIZE;
            String existing = readKey(idx, offset);

            if (existing.equals(key)) return forInsert ? DUPLICATE : offset;
            if (existing.equals(EMPTY_KEY)) {
                return forInsert ? (firstFree != NOT_FOUND ? firstFree : offset) : NOT_FOUND;
            }
            if (forInsert && firstFree == NOT_FOUND && existing.equals(DELETED_KEY)) firstFree = offset;

            bucket = (bucket + 1) % TABLE_SIZE;
        } while (bucket != home);

        return forInsert ? firstFree : NOT_FOUND;
    }

    private static String readKey(RandomAccessFile idx, long slot) throws IOException {
        byte[] raw = new byte[KEY_BYTES];
        idx.seek(slot);
        idx.readFully(raw);
        return FixedText.get(ByteBuffer.wrap(raw), KEY_LEN);
    }

    private static long readOffset(RandomAccessFile idx, long slot) throws IOException {
        idx.seek(slot + KEY_BYTES);
        return idx.readLong();
    }

    private static void writeEntry(RandomAccessFile idx, long slot, String key, long dataOffset) throws IOException {
        idx.seek(slot);
        idx.write(entry(key, dataOffset));
    }

    private static void bury(RandomAccessFile idx, long slot) throws IOException {
        writeEntry(idx, slot, DELETED_KEY, NOT_FOUND);
    }

    private static byte[] entry(String key, long dataOffset) {
        ByteBuffer buf = ByteBuffer.allocate(ENTRY_SIZE);
        FixedText.put(buf, key, KEY_LEN);
        buf.putLong(dataOffset);
        return buf.array();
    }

    private void resetIndex() throws IOException {
        byte[] empty = entry(EMPTY_KEY, NOT_FOUND);
        try (OutputStream out = new BufferedOutputStream(new FileOutputStream(hashFile))) {
            for (int i = 0; i < TABLE_SIZE; i++) out.write(empty);
        }
    }

    private Order findByKey(String key) {
        try (RandomAccessFile data = new RandomAccessFile(dataFile, "r");
             RandomAccessFile idx = new RandomAccessFile(hashFile, "r")) {

            long slot = findSlot(idx, key, false);
            return slot == NOT_FOUND ? null : readOrder(data, readOffset(idx, slot));
        } catch (IOException e) {
            fail(e);
            return null;
        }
    }

    private static Order readOrder(RandomAccessFile data, long offset) throws IOException {
        data.seek(offset);
        return Order.readFrom(data);
    }

    private static File backupData(String prefix) {
        return new File(prefix + "_data.bin");
    }

    private static File backupHash(String prefix) {
        return new File(prefix + "_hash.hash");
    }

    private static boolean copy(File from, File to) {
        try {
            Files.copy(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException e) {
            return fail(e);
        }
    }

    private static boolean fail(IOException e) {
        System.err.println("Ошибка БД: " + e);
        return false;
    }
}