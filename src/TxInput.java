import java.io.Serializable;

public class TxInput implements Serializable {
    private static final long serialVersionUID = 1L;

    private final String txid;
    private final int outputIndex;

    public TxInput(String txid, int outputIndex) {
        this.txid = txid;
        this.outputIndex = outputIndex;
    }

    public String getTxid() { return txid; }
    public int getOutputIndex() { return outputIndex; }

    public String getUtxoKey() {
        return txid + ":" + outputIndex;
    }

    @Override
    public String toString() {
        String shortId = txid.length() > 10 ? txid.substring(0, 10) + "..." : txid;
        return shortId + "[" + outputIndex + "]";
    }
}
