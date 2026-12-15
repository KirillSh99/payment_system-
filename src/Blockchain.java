import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class Blockchain {
    public static final int DIFFICULTY = 2;
    private static final double EPS = 1e-6;

    private final List<Block> chain = new ArrayList<>();
    private final List<Transaction> pendingPool = new ArrayList<>();

    public Blockchain() {
        Block genesis = new Block(0, Collections.emptyList(), "0", 0L);
        genesis.mineBlock(DIFFICULTY);
        chain.add(genesis);
    }

    // Пересчёт состояния всех UTXO проходом по всей цепочке от генезиса до последнего блока
    public synchronized Map<String, UTXO> collectAllUtxos() {
        Map<String, UTXO> utxoMap = new LinkedHashMap<>();
        for (Block block : chain) {
            for (Transaction tx : block.getTransactions()) {
                for (TxInput in : tx.getInputs()) {
                    UTXO spentUtxo = utxoMap.get(in.getUtxoKey());
                    if (spentUtxo != null) {
                        spentUtxo.setSpent(true);
                    }
                }
                for (UTXO out : tx.getOutputs()) {
                    UTXO fresh = new UTXO(tx.getTxid(), out.getOutputIndex(), out.getOwner(), out.getAmount(), false);
                    utxoMap.put(fresh.getUtxoKey(), fresh);
                }
            }
        }
        return utxoMap;
    }

    // Баланс = сумма непотраченных UTXO пользователя по всей цепочке
    public synchronized double getBalance(String user) {
        double balance = 0.0;
        for (UTXO utxo : collectAllUtxos().values()) {
            if (utxo.getOwner().equals(user) && !utxo.isSpent()) {
                balance += utxo.getAmount();
            }
        }
        return round2(balance);
    }

    public synchronized List<UTXO> getUnspentUtxos(String user) {
        List<UTXO> result = new ArrayList<>();
        for (UTXO utxo : collectAllUtxos().values()) {
            if (utxo.getOwner().equals(user) && !utxo.isSpent()) {
                result.add(utxo);
            }
        }
        return result;
    }

    public synchronized List<UTXO> getAllUserUtxos(String user) {
        List<UTXO> result = new ArrayList<>();
        for (UTXO utxo : collectAllUtxos().values()) {
            if (utxo.getOwner().equals(user)) {
                result.add(utxo);
            }
        }
        return result;
    }

    public synchronized void addToPendingPool(Transaction tx) {
        pendingPool.add(tx);
    }

    public synchronized void removeFromPendingPool(String txid) {
        pendingPool.removeIf(t -> t.getTxid().equals(txid));
    }

    public synchronized int getPendingPoolSize() {
        return pendingPool.size();
    }

    public synchronized boolean hasTransaction(String txid) {
        for (Block block : chain) {
            for (Transaction tx : block.getTransactions()) {
                if (tx.getTxid().equals(txid)) {
                    return true;
                }
            }
        }
        return false;
    }

    // Поиск последней подтверждённой транзакции (приоритет — перевод между пользователями)
    public synchronized Transaction getLatestTransactionForEmulation() {
        Transaction fallback = null;
        for (int i = chain.size() - 1; i >= 1; i--) {
            List<Transaction> txs = chain.get(i).getTransactions();
            for (int j = txs.size() - 1; j >= 0; j--) {
                Transaction tx = txs.get(j);
                if (!tx.isCoinbase()) {
                    return tx;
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
        markSpentOutputsInChain(confirmedTx);
        removeFromPendingPool(confirmedTx.getTxid());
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
            markSpentOutputsInChain(tx);
            removeFromPendingPool(tx.getTxid());
        }
        return true;
    }

    private void markSpentOutputsInChain(Transaction tx) {
        for (TxInput in : tx.getInputs()) {
            for (Block block : chain) {
                for (Transaction prevTx : block.getTransactions()) {
                    if (prevTx.getTxid().equals(in.getTxid())) {
                        for (UTXO out : prevTx.getOutputs()) {
                            if (out.getOutputIndex() == in.getOutputIndex()) {
                                out.setSpent(true);
                            }
                        }
                    }
                }
            }
        }
    }

    // Проверка целостности цепочки: хеши блоков, связи, хеши транзакций и отсутствие двойной траты UTXO
    public synchronized boolean isChainValid() {
        Map<String, UTXO> tracker = new LinkedHashMap<>();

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
                if (!tx.calculateHash().equals(tx.getTxid())) {
                    return false;
                }

                double inputSum = 0.0;
                if (!tx.isCoinbase()) {
                    for (TxInput in : tx.getInputs()) {
                        UTXO ref = tracker.get(in.getUtxoKey());
                        if (ref == null || ref.isSpent()) {
                            return false; // Двойная трата или несуществующий UTXO
                        }
                        ref.setSpent(true);
                        inputSum += ref.getAmount();
                    }
                }

                double outputSum = 0.0;
                for (UTXO out : tx.getOutputs()) {
                    if (out.getAmount() <= 0) {
                        return false;
                    }
                    outputSum += out.getAmount();
                    UTXO created = new UTXO(tx.getTxid(), out.getOutputIndex(), out.getOwner(), out.getAmount(), false);
                    tracker.put(created.getUtxoKey(), created);
                }

                if (!tx.isCoinbase() && Math.abs(inputSum - outputSum) > EPS) {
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

    public static double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}