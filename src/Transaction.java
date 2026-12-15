import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class Transaction implements Serializable {
    private static final long serialVersionUID = 1L;

    private final List<TxInput> inputs;
    private final List<UTXO> outputs;
    private final long timestamp;
    private final String txid;
    private String status;

    public Transaction(List<TxInput> inputs, List<UTXO> outputs) {
        this.inputs = new ArrayList<>(inputs);
        this.outputs = new ArrayList<>();
        for (UTXO out : outputs) {
            this.outputs.add(out.copy());
        }
        this.timestamp = System.currentTimeMillis();
        this.status = "PENDING";
        this.txid = calculateHash();
        for (UTXO out : this.outputs) {
            out.setTxid(this.txid);
        }
    }

    private Transaction(List<TxInput> inputs, List<UTXO> outputs, long timestamp, String txid, String status) {
        this.inputs = new ArrayList<>(inputs);
        this.outputs = new ArrayList<>();
        for (UTXO out : outputs) {
            this.outputs.add(out.copy());
        }
        this.timestamp = timestamp;
        this.txid = txid;
        this.status = status;
    }

    public static Transaction createCoinbase(String owner, double amount) {
        List<UTXO> outs = new ArrayList<>();
        outs.add(new UTXO("", 0, owner, amount, false));
        return new Transaction(Collections.emptyList(), outs);
    }

    public static Transaction createFakeUtxoTransfer(String receiver, double amount) {
        List<TxInput> fakeInputs = new ArrayList<>();
        fakeInputs.add(new TxInput("0000000000000000fakeutxo", 0));
        List<UTXO> outs = new ArrayList<>();
        outs.add(new UTXO("", 0, receiver, amount, false));
        return new Transaction(fakeInputs, outs);
    }

    public Transaction createExactCopy() {
        List<UTXO> copiedOutputs = new ArrayList<>();
        for (UTXO out : outputs) {
            copiedOutputs.add(new UTXO(out.getTxid(), out.getOutputIndex(), out.getOwner(), out.getAmount(), false));
        }
        return new Transaction(inputs, copiedOutputs, timestamp, txid, "PENDING");
    }

    public Transaction createTamperedAmountCopy(double newAmount) {
        List<UTXO> tamperedOutputs = new ArrayList<>();
        for (int i = 0; i < outputs.size(); i++) {
            UTXO out = outputs.get(i);
            double amt = (i == 0) ? newAmount : out.getAmount();
            tamperedOutputs.add(new UTXO(out.getTxid(), out.getOutputIndex(), out.getOwner(), amt, false));
        }
        return new Transaction(inputs, tamperedOutputs, timestamp, txid, "PENDING");
    }

    public Transaction createTamperedReceiverCopy(String newReceiver) {
        List<UTXO> tamperedOutputs = new ArrayList<>();
        for (int i = 0; i < outputs.size(); i++) {
            UTXO out = outputs.get(i);
            String owner = (i == 0) ? newReceiver : out.getOwner();
            tamperedOutputs.add(new UTXO(out.getTxid(), out.getOutputIndex(), owner, out.getAmount(), false));
        }
        return new Transaction(inputs, tamperedOutputs, timestamp, txid, "PENDING");
    }

    public boolean isCoinbase() {
        return inputs.isEmpty();
    }

    public String calculateHash() {
        StringBuilder sbData = new StringBuilder();
        sbData.append(timestamp).append("|IN:");
        for (TxInput in : inputs) {
            sbData.append(in.getTxid()).append(":").append(in.getOutputIndex()).append(",");
        }
        sbData.append("|OUT:");
        for (UTXO out : outputs) {
            sbData.append(out.getOutputIndex())
                    .append(":")
                    .append(out.getOwner())
                    .append(":")
                    .append(Double.toString(out.getAmount()))
                    .append(",");
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(sbData.toString().getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : bytes) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (Exception e) {
            throw new RuntimeException("Ошибка вычисления SHA-256 для транзакции", e);
        }
    }

    public List<TxInput> getInputs() { return new ArrayList<>(inputs); }
    public List<UTXO> getOutputs() { return outputs; }
    public long getTimestamp() { return timestamp; }
    public String getTxid() { return txid; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    @Override
    public String toString() {
        String shortId = txid.length() > 10 ? txid.substring(0, 10) + "..." : txid;
        StringBuilder outDesc = new StringBuilder();
        for (int i = 0; i < outputs.size(); i++) {
            UTXO o = outputs.get(i);
            if (i > 0) outDesc.append(", ");
            outDesc.append(o.getOwner()).append(":").append(String.format("%.2f", o.getAmount()));
        }
        String inDesc = isCoinbase() ? "COINBASE (пополнение)" : inputs.toString();
        return String.format("[txid=%s | статус=%s | входы=%s -> выходы=(%s)]",
                shortId, status, inDesc, outDesc);
    }
}