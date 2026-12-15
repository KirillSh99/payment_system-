import java.io.Serializable;

public class UTXO implements Serializable {
    private static final long serialVersionUID = 1L;

    private String txid;
    private final int outputIndex;
    private final String owner;
    private final double amount;
    private boolean spent;

    public UTXO(String txid, int outputIndex, String owner, double amount, boolean spent) {
        this.txid = txid;
        this.outputIndex = outputIndex;
        this.owner = owner;
        this.amount = amount;
        this.spent = spent;
    }

    public UTXO copy() {
        return new UTXO(txid, outputIndex, owner, amount, spent);
    }

    public String getUtxoKey() {
        return txid + ":" + outputIndex;
    }

    public String getTxid() { return txid; }
    public void setTxid(String txid) { this.txid = txid; }
    public int getOutputIndex() { return outputIndex; }
    public String getOwner() { return owner; }
    public double getAmount() { return amount; }
    public boolean isSpent() { return spent; }
    public void setSpent(boolean spent) { this.spent = spent; }

    @Override
    public String toString() {
        String shortId = (txid != null && txid.length() > 10) ? txid.substring(0, 10) + "..." : String.valueOf(txid);
        return String.format("UTXO{txid=%s, index=%d, владелец=%s, сумма=%.2f, потрачен=%s}",
                shortId, outputIndex, owner, amount, spent ? "ДА" : "НЕТ");
    }
}
