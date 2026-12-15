import java.io.Serializable;

public class Message implements Serializable {
    private static final long serialVersionUID = 1L;

    public enum Type {
        CLIENT_DEPOSIT,
        CLIENT_TRANSFER,
        CLIENT_BALANCE,
        CLIENT_GET_UTXOS,
        CLIENT_VERIFY_CHAIN,
        CLIENT_EMULATE_REPLAY,
        CLIENT_EMULATE_TAMPER,
        SERVER_RESPONSE,
        P2P_VOTE_REQUEST,
        P2P_VOTE_RESPONSE,
        P2P_COMMIT_BLOCK,
        P2P_COMMIT_ACK
    }

    private final Type type;
    private String fromNode;
    private String sender;
    private String receiver;
    private double amount;
    private int tamperMode;
    private Transaction transaction;
    private Block block;
    private boolean success;
    private String text;
    private double balance;

    public Message(Type type) {
        this.type = type;
    }

    public static Message response(boolean success, String text) {
        Message msg = new Message(Type.SERVER_RESPONSE);
        msg.setSuccess(success);
        msg.setText(text);
        return msg;
    }

    public Type getType() { return type; }
    public String getFromNode() { return fromNode; }
    public void setFromNode(String fromNode) { this.fromNode = fromNode; }
    public String getSender() { return sender; }
    public void setSender(String sender) { this.sender = sender; }
    public String getReceiver() { return receiver; }
    public void setReceiver(String receiver) { this.receiver = receiver; }
    public double getAmount() { return amount; }
    public void setAmount(double amount) { this.amount = amount; }
    public int getTamperMode() { return tamperMode; }
    public void setTamperMode(int tamperMode) { this.tamperMode = tamperMode; }
    public Transaction getTransaction() { return transaction; }
    public void setTransaction(Transaction transaction) { this.transaction = transaction; }
    public Block getBlock() { return block; }
    public void setBlock(Block block) { this.block = block; }
    public boolean isSuccess() { return success; }
    public void setSuccess(boolean success) { this.success = success; }
    public String getText() { return text; }
    public void setText(String text) { this.text = text; }
    public double getBalance() { return balance; }
    public void setBalance(double balance) { this.balance = balance; }
}