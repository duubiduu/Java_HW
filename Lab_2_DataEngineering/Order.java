import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;

public final class Order {
    private static final int DATE_LEN = 11;
    private static final int CLIENT_LEN = 17;
    private static final int PLATE_LEN = 10;
    public static final int RECORD_SIZE =
            Long.BYTES + DATE_LEN * 2 + Double.BYTES + CLIENT_LEN * 2 + PLATE_LEN * 2 + Integer.BYTES + 1;

    private final long id;
    private final String date;
    private final double cost;
    private final String clientId;
    private final String carPlate;
    private final int mechanicId;
    private boolean deleted;

    public Order(long id, String date, double cost, String clientId, String carPlate, int mechanicId) {
        this.id = id;
        this.date = date;
        this.cost = cost;
        this.clientId = clientId;
        this.carPlate = carPlate;
        this.mechanicId = mechanicId;
    }

    public long getId() { return id; }
    public String getDate() { return date; }
    public double getCost() { return cost; }
    public String getClientId() { return clientId; }
    public String getCarPlate() { return carPlate; }
    public int getMechanicId() { return mechanicId; }
    public boolean isDeleted() { return deleted; }
    public void markDeleted() { deleted = true; }

    public void writeTo(RandomAccessFile file) throws IOException {
        ByteBuffer buf = ByteBuffer.allocate(RECORD_SIZE);
        buf.putLong(id);
        FixedText.put(buf, date, DATE_LEN);
        buf.putDouble(cost);
        FixedText.put(buf, clientId, CLIENT_LEN);
        FixedText.put(buf, carPlate, PLATE_LEN);
        buf.putInt(mechanicId);
        buf.put((byte) (deleted ? 1 : 0));
        file.write(buf.array());
    }

    public static Order readFrom(RandomAccessFile file) throws IOException {
        byte[] raw = new byte[RECORD_SIZE];
        file.readFully(raw);
        ByteBuffer buf = ByteBuffer.wrap(raw);

        long id = buf.getLong();
        String date = FixedText.get(buf, DATE_LEN);
        double cost = buf.getDouble();
        String clientId = FixedText.get(buf, CLIENT_LEN);
        String carPlate = FixedText.get(buf, PLATE_LEN);
        int mechanicId = buf.getInt();

        Order order = new Order(id, date, cost, clientId, carPlate, mechanicId);
        order.deleted = buf.get() != 0;
        return order;
    }
}
