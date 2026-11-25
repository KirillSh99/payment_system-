import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.UUID;

public class Transaction implements Serializable {
    private static final long serialVersionUID = 1L;

    private final String id;
    private final String sender;
    private final String receiver;
    private final double amount;
    private final long timestamp;
    private final String hash;
    private String status;

    public Transaction(String sender, String receiver, double amount) {
        this.id = UUID.randomUUID().toString().substring(0, 8);
        this.sender = sender;
        this.receiver = receiver;
        this.amount = amount;
        this.timestamp = System.currentTimeMillis();
        this.status = "PENDING";
        this.hash = calculateHash();
    }

    private Transaction(String id, String sender, String receiver, double amount, long timestamp, String hash, String status) {
        this.id = id;
        this.sender = sender;
        this.receiver = receiver;
        this.amount = amount;
        this.timestamp = timestamp;
        this.hash = hash;
        this.status = status;
    }

    public Transaction createExactCopy() {
        return new Transaction(id, sender, receiver, amount, timestamp, hash, "PENDING");
    }

    public Transaction createTamperedCopy(double newAmount) {
        return new Transaction(id, sender, receiver, newAmount, timestamp, hash, "PENDING");
    }

    public String calculateHash() {
        String data = id + "|" + sender + "|" + receiver + "|" + Double.toString(amount) + "|" + timestamp;
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(data.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : bytes) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new RuntimeException("Ошибка вычисления SHA-256 для транзакции", e);
        }
    }

    public String getId() { return id; }
    public String getSender() { return sender; }
    public String getReceiver() { return receiver; }
    public double getAmount() { return amount; }
    public long getTimestamp() { return timestamp; }
    public String getHash() { return hash; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    @Override
    public String toString() {
        return String.format("[%s] %s -> %s : %.2f (статус: %s, хеш: %s...)",
                id, sender, receiver, amount, status, hash.substring(0, 10));
    }
}