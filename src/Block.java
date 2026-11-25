import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;

public class Block implements Serializable {
    private static final long serialVersionUID = 1L;

    private final int index;
    private final long timestamp;
    private final List<Transaction> transactions;
    private final String previousHash;
    private int nonce;
    private String hash;

    public Block(int index, List<Transaction> transactions, String previousHash, long timestamp) {
        this.index = index;
        this.transactions = new ArrayList<>(transactions);
        this.previousHash = previousHash;
        this.timestamp = timestamp;
        this.nonce = 0;
        this.hash = calculateHash();
    }

    public String calculateHash() {
        StringBuilder txData = new StringBuilder();
        for (Transaction tx : transactions) {
            txData.append(tx.getHash()).append(";");
        }
        String data = index + "|" + timestamp + "|" + previousHash + "|" + nonce + "|" + txData;
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(data.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : bytes) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new RuntimeException("Ошибка вычисления SHA-256 для блока", e);
        }
    }

    public void mineBlock(int difficulty) {
        StringBuilder prefixBuilder = new StringBuilder();
        for (int i = 0; i < difficulty; i++) {
            prefixBuilder.append('0');
        }
        String target = prefixBuilder.toString();
        while (!hash.startsWith(target)) {
            nonce++;
            hash = calculateHash();
        }
    }

    public int getIndex() { return index; }
    public long getTimestamp() { return timestamp; }
    public List<Transaction> getTransactions() { return new ArrayList<>(transactions); }
    public String getPreviousHash() { return previousHash; }
    public int getNonce() { return nonce; }
    public String getHash() { return hash; }
}
