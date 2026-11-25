import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class Blockchain {
    public static final int DIFFICULTY = 2;

    private final List<Block> chain = new ArrayList<>();
    private final List<Transaction> pendingPool = new ArrayList<>();

    public Blockchain() {
        Block genesis = new Block(0, Collections.emptyList(), "0", 0L);
        genesis.mineBlock(DIFFICULTY);
        chain.add(genesis);
    }

    public synchronized double getBalance(String user) {
        double balance = 0.0;
        for (Block block : chain) {
            for (Transaction tx : block.getTransactions()) {
                if (tx.getSender().equals(user)) {
                    balance -= tx.getAmount();
                }
                if (tx.getReceiver().equals(user)) {
                    balance += tx.getAmount();
                }
            }
        }
        return balance;
    }

    public synchronized void addToPendingPool(Transaction tx) {
        pendingPool.add(tx);
    }

    public synchronized void removeFromPendingPool(String txId) {
        pendingPool.removeIf(t -> t.getId().equals(txId));
    }

    public synchronized int getPendingPoolSize() {
        return pendingPool.size();
    }

    public synchronized Transaction findTransactionById(String txId) {
        for (Block block : chain) {
            for (Transaction tx : block.getTransactions()) {
                if (tx.getId().equals(txId)) {
                    return tx;
                }
            }
        }
        return null;
    }

    public synchronized boolean hasTransactionHash(String txHash) {
        for (Block block : chain) {
            for (Transaction tx : block.getTransactions()) {
                if (tx.getHash().equals(txHash)) {
                    return true;
                }
            }
        }
        return false;
    }

    public synchronized Transaction getLatestTransactionForEmulation() {
        Transaction fallback = null;
        for (int i = chain.size() - 1; i >= 1; i--) {
            List<Transaction> txs = chain.get(i).getTransactions();
            for (int j = txs.size() - 1; j >= 0; j--) {
                Transaction tx = txs.get(j);
                if (!tx.getSender().equals("System")) {
                    return tx; // Приоритет — перевод между пользователями
                }
                if (fallback == null) {
                    fallback = tx;
                }
            }
        }
        return fallback;
    }

    public synchronized Block mineAndAddBlock(Transaction confirmedTx) {
        Block lastBlock = chain.get(chain.size() - 1);
        List<Transaction> txList = new ArrayList<>();
        txList.add(confirmedTx);

        Block newBlock = new Block(lastBlock.getIndex() + 1, txList, lastBlock.getHash(), System.currentTimeMillis());
        newBlock.mineBlock(DIFFICULTY);
        chain.add(newBlock);
        removeFromPendingPool(confirmedTx.getId());
        return newBlock;
    }

    public synchronized boolean addSyncedBlock(Block block) {
        Block lastBlock = chain.get(chain.size() - 1);
        if (block.getIndex() != lastBlock.getIndex() + 1) {
            return false;
        }
        if (!block.getPreviousHash().equals(lastBlock.getHash())) {
            return false;
        }
        if (!block.calculateHash().equals(block.getHash())) {
            return false;
        }
        chain.add(block);
        for (Transaction tx : block.getTransactions()) {
            removeFromPendingPool(tx.getId());
        }
        return true;
    }

    public synchronized boolean isChainValid() {
        for (int i = 0; i < chain.size(); i++) {
            Block current = chain.get(i);
            if (!current.calculateHash().equals(current.getHash())) {
                return false;
            }
            if (i > 0) {
                Block previous = chain.get(i - 1);
                if (!current.getPreviousHash().equals(previous.getHash())) {
                    return false;
                }
            }
            for (Transaction tx : current.getTransactions()) {
                if (!tx.calculateHash().equals(tx.getHash())) {
                    return false;
                }
            }
        }
        return true;
    }

    public synchronized int getBlockCount() {
        return chain.size();
    }

    public synchronized String getLastBlockHash() {
        return chain.get(chain.size() - 1).getHash();
    }
}