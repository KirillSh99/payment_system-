import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class NodeServer {
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final double EPS = 1e-6;

    private final String ownerName;
    private final int port;
    private final List<NodeConfig.PeerInfo> peers;
    private final Blockchain blockchain;

    public NodeServer(String ownerName) {
        NodeConfig.PeerInfo self = NodeConfig.getNode(ownerName);
        if (self == null) {
            throw new IllegalArgumentException("Неизвестный узел: " + ownerName);
        }
        this.ownerName = self.ownerName;
        this.port = self.port;
        this.peers = NodeConfig.getPeersFor(this.ownerName);
        this.blockchain = new Blockchain();
    }

    public void start() {
        log("=====================================================");
        log("Запуск UTXO-узла пользователя «" + ownerName + "» на порту " + port);
        log("P2P-соседи (прямое подключение): " + peers);
        log("Генезис-блок создан. Хеш: " + blockchain.getLastBlockHash().substring(0, 16) + "...");
        log("=====================================================");

        try (ServerSocket serverSocket = new ServerSocket(port)) {
            while (true) {
                Socket socket = serverSocket.accept();
                new Thread(() -> handleConnection(socket)).start();
            }
        } catch (IOException e) {
            log("Критическая ошибка сервера: " + e.getMessage());
        }
    }

    private void handleConnection(Socket socket) {
        try (Socket s = socket;
             ObjectOutputStream out = new ObjectOutputStream(s.getOutputStream());
             ObjectInputStream in = new ObjectInputStream(s.getInputStream())) {

            Message request = (Message) in.readObject();
            Message response = processMessage(request);
            out.writeObject(response);
            out.flush();

        } catch (Exception e) {
            log("Ошибка обработки входящего соединения: " + e.getMessage());
        }
    }

    private Message processMessage(Message request) {
        switch (request.getType()) {
            case CLIENT_DEPOSIT:
                return handleClientDeposit(request);
            case CLIENT_TRANSFER:
                return handleClientTransfer(request);
            case CLIENT_BALANCE:
                return handleClientBalance();
            case CLIENT_GET_UTXOS:
                return handleClientGetUtxos();
            case CLIENT_VERIFY_CHAIN:
                return handleClientVerifyChain();
            case CLIENT_EMULATE_REPLAY:
                return handleClientEmulateReplay();
            case CLIENT_EMULATE_TAMPER:
                return handleClientEmulateTamper(request);
            case P2P_VOTE_REQUEST:
                return handleP2PVoteRequest(request);
            case P2P_COMMIT_BLOCK:
                return handleP2PCommitBlock(request);
            default:
                return Message.response(false, "Неизвестный тип запроса.");
        }
    }


    private Message handleClientDeposit(Message request) {
        double amount = Blockchain.round2(request.getAmount());
        log("[КЛИЕНТ] Запрос на пополнение баланса (создание UTXO) на сумму: " + amount);

        if (amount <= 0) {
            return Message.response(false, "Ошибка: Сумма пополнения должна быть больше 0.");
        }

        Transaction tx = Transaction.createCoinbase(ownerName, amount);
        return proposeAndReachConsensus(tx, false);
    }

    private Message handleClientTransfer(Message request) {
        String receiver = NodeConfig.normalizeUserName(request.getReceiver());
        double amount = Blockchain.round2(request.getAmount());
        log("[КЛИЕНТ] Запрос на UTXO-перевод: " + ownerName + " -> " + request.getReceiver() + " : " + amount);

        if (receiver == null) {
            return Message.response(false, "Ошибка: Пользователь «" + request.getReceiver() + "» не существует. Доступны: " + NodeConfig.getAllUserNames());
        }
        if (receiver.equals(ownerName)) {
            return Message.response(false, "Ошибка: Попытка перевода самому себе запрещена.");
        }
        if (amount <= 0) {
            return Message.response(false, "Ошибка: Сумма перевода должна быть больше 0.");
        }

        List<UTXO> availableUtxos = blockchain.getUnspentUtxos(ownerName);
        List<TxInput> selectedInputs = new ArrayList<>();
        double accumulated = 0.0;

        for (UTXO utxo : availableUtxos) {
            selectedInputs.add(new TxInput(utxo.getTxid(), utxo.getOutputIndex()));
            accumulated = Blockchain.round2(accumulated + utxo.getAmount());
            if (accumulated + EPS >= amount) {
                break;
            }
        }

        if (accumulated + EPS < amount) {
            log("[ОТКЛОНЕНО ЛОКАЛЬНО] Недостаточно средств в UTXO. Доступно: " + accumulated + ", требуется: " + amount);
            return Message.response(false, String.format("Ошибка: Недостаточно средств (доступно по UTXO: %.2f).", accumulated));
        }

        List<UTXO> outputs = new ArrayList<>();
        outputs.add(new UTXO("", 0, receiver, amount, false));

        double change = Blockchain.round2(accumulated - amount);
        if (change > EPS) {
            outputs.add(new UTXO("", 1, ownerName, change, false));
        }

        Transaction tx = new Transaction(selectedInputs, outputs);
        log("[UTXO] Сформирована транзакция: потрачено входов = " + selectedInputs.size() +
                " (сумма " + accumulated + "), перевод = " + amount + ", сдача = " + change);
        return proposeAndReachConsensus(tx, false);
    }

    private Message handleClientBalance() {
        double balance = blockchain.getBalance(ownerName);
        log("[КЛИЕНТ] Запрос баланса пользователя «" + ownerName + "» (по UTXO): " + balance);
        Message resp = Message.response(true, String.format("Текущий баланс пользователя «%s»: %.2f", ownerName, balance));
        resp.setBalance(balance);
        return resp;
    }

    private Message handleClientGetUtxos() {
        List<UTXO> userUtxos = blockchain.getAllUserUtxos(ownerName);
        log("[КЛИЕНТ] Запрос списка UTXO пользователя «" + ownerName + "» (всего записей: " + userUtxos.size() + ")");

        if (userUtxos.isEmpty()) {
            return Message.response(true, "У пользователя «" + ownerName + "» пока нет выходов UTXO.");
        }

        StringBuilder sb = new StringBuilder();
        sb.append("UTXO пользователя «").append(ownerName).append("»:\n");
        sb.append("--- Непотраченные (доступны для перевода) ---\n");
        int unspentCount = 0;
        double totalUnspent = 0.0;
        for (UTXO u : userUtxos) {
            if (!u.isSpent()) {
                sb.append("  ").append(u).append("\n");
                unspentCount++;
                totalUnspent += u.getAmount();
            }
        }
        if (unspentCount == 0) {
            sb.append("  (нет непотраченных выходов)\n");
        }

        sb.append("--- Потраченные выходы ---\n");
        int spentCount = 0;
        for (UTXO u : userUtxos) {
            if (u.isSpent()) {
                sb.append("  ").append(u).append("\n");
                spentCount++;
            }
        }
        if (spentCount == 0) {
            sb.append("  (нет потраченных выходов)\n");
        }

        sb.append(String.format("Итого доступный баланс: %.2f", Blockchain.round2(totalUnspent)));
        return Message.response(true, sb.toString());
    }

    private Message handleClientVerifyChain() {
        boolean valid = blockchain.isChainValid();
        int count = blockchain.getBlockCount();
        String lastHash = blockchain.getLastBlockHash();
        log("[КЛИЕНТ] Техническая проверка цепочки и отсутствия двойных трат: " + (valid ? "ВАЛИДНА" : "НАРУШЕНА"));
        String text = String.format(
                "Целостность локальной цепочки и UTXO (проверка двойных трат): %s\nКоличество блоков: %d\nХеш последнего блока: %s",
                valid ? "ВАЛИДНА (OK)" : "НАРУШЕНА (ОШИБКА)", count, lastHash);
        return Message.response(valid, text);
    }

    private Message handleClientEmulateReplay() {
        log("[КЛИЕНТ / ВИЗАНТИЙСКИЙ СЦЕНАРИЙ] Запрос на эмуляцию повторной транзакции.");
        Transaction existing = blockchain.getLatestTransactionForEmulation();
        if (existing == null) {
            return Message.response(false, "Ошибка: В блокчейне ещё нет подтверждённых транзакций для повтора.");
        }

        Transaction replayTx = existing.createExactCopy();
        log("[ЭМУЛЯЦИЯ ПОВТОРА] Повторная рассылка уже подтверждённой транзакции: " + replayTx);
        return proposeAndReachConsensus(replayTx, true);
    }

    private Message handleClientEmulateTamper(Message request) {
        int mode = request.getTamperMode();
        log("[КЛИЕНТ / ВИЗАНТИЙСКИЙ СЦЕНАРИЙ] Запрос на эмуляцию подделки транзакции (режим=" + mode + ").");

        Transaction tamperedTx;
        if (mode == 3) {
            String target = NodeConfig.normalizeUserName(request.getReceiver());
            if (target == null) {
                target = ownerName;
            }
            double amt = request.getAmount() > 0 ? Blockchain.round2(request.getAmount()) : 500.0;
            tamperedTx = Transaction.createFakeUtxoTransfer(target, amt);
            log("[ЭМУЛЯЦИЯ ПОДДЕЛКИ UTXO] Сформирована транзакция со ссылкой на несуществующий UTXO: " + tamperedTx);
        } else {
            Transaction existing = blockchain.getLatestTransactionForEmulation();
            if (existing == null) {
                return Message.response(false, "Ошибка: В блокчейне ещё нет транзакций для подделки. Сначала выполните транзакцию.");
            }
            if (mode == 2) {
                String fakeReceiver = NodeConfig.normalizeUserName(request.getReceiver());
                if (fakeReceiver == null) {
                    return Message.response(false, "Ошибка: Указан несуществующий получатель.");
                }
                tamperedTx = existing.createTamperedReceiverCopy(fakeReceiver);
                log("[ЭМУЛЯЦИЯ ПОДДЕЛКИ ПОЛУЧАТЕЛЯ] Получатель изменён на «" + fakeReceiver + "» с сохранением старого txid.");
            } else {
                double fakeAmount = Blockchain.round2(request.getAmount());
                if (fakeAmount <= 0) {
                    return Message.response(false, "Ошибка: Поддельная сумма должна быть больше 0.");
                }
                if (Math.abs(existing.getOutputs().get(0).getAmount() - fakeAmount) < EPS) {
                    return Message.response(false, "Ошибка: Укажите сумму, отличную от исходной (" + existing.getOutputs().get(0).getAmount() + ").");
                }
                tamperedTx = existing.createTamperedAmountCopy(fakeAmount);
                log("[ЭМУЛЯЦИЯ ПОДДЕЛКИ СУММЫ] Сумма выхода изменена на " + fakeAmount + " с сохранением старого txid.");
            }
        }

        return proposeAndReachConsensus(tamperedTx, true);
    }

    private Message proposeAndReachConsensus(Transaction tx, boolean isByzantineEmulation) {
        blockchain.addToPendingPool(tx);
        log("[ПУЛ] Транзакция добавлена в pendingPool (размер пула: " + blockchain.getPendingPoolSize() + "): " + tx);

        int votesFor = 0;
        List<String> rejectionReasons = new ArrayList<>();

        if (isByzantineEmulation) {
            votesFor = 1;
            log("[ГОЛОСОВАНИЕ] Узел «" + ownerName + "» (эмуляция атаки) голосует: ЗА (1/" + NodeConfig.TOTAL_NODES + ")");
        } else {
            String localError = validateTransaction(tx, ownerName);
            if (localError != null) {
                tx.setStatus("REJECTED");
                blockchain.removeFromPendingPool(tx.getTxid());
                log("[ГОЛОСОВАНИЕ] Локальная проверка не пройдена: " + localError);
                return Message.response(false, "Ошибка: " + localError);
            }
            votesFor = 1;
            log("[ГОЛОСОВАНИЕ] Узел «" + ownerName + "» проверил UTXO и хеш, голосует: ЗА (1/" + NodeConfig.TOTAL_NODES + ")");
        }

        Message voteRequest = new Message(Message.Type.P2P_VOTE_REQUEST);
        voteRequest.setFromNode(ownerName);
        voteRequest.setTransaction(tx);

        int connectionErrors = 0;
        for (NodeConfig.PeerInfo peer : peers) {
            log("[P2P -> " + peer.ownerName + "] Отправка транзакции на голосование напрямую (" + peer.host + ":" + peer.port + ")...");
            Message peerReply = sendP2PMessage(peer, voteRequest);
            if (peerReply == null) {
                connectionErrors++;
                log("[P2P <- " + peer.ownerName + "] ОШИБКА СВЯЗИ с узлом " + peer.ownerName);
                rejectionReasons.add("Ошибка связи с узлом " + peer.ownerName);
            } else if (peerReply.isSuccess()) {
                votesFor++;
                log("[P2P <- " + peer.ownerName + "] Голос: ЗА (" + peerReply.getText() + ")");
            } else {
                log("[P2P <- " + peer.ownerName + "] Голос: ПРОТИВ (" + peerReply.getText() + ")");
                rejectionReasons.add(peerReply.getText());
            }
        }

        log("[КОНСЕНСУС] Итог голосования: ЗА = " + votesFor + " из " + NodeConfig.TOTAL_NODES +
                " (критическая масса: " + NodeConfig.CRITICAL_MASS + ")");

        if (votesFor >= NodeConfig.CRITICAL_MASS) {
            tx.setStatus("CONFIRMED");
            Block minedBlock = blockchain.mineAndAddBlock(tx);
            log("[МАЙНИНГ] Блок #" + minedBlock.getIndex() + " намайнен (nonce=" + minedBlock.getNonce() +
                    ", хеш=" + minedBlock.getHash().substring(0, 16) + "...). UTXO обновлены.");

            Message commitMsg = new Message(Message.Type.P2P_COMMIT_BLOCK);
            commitMsg.setFromNode(ownerName);
            commitMsg.setBlock(minedBlock);

            for (NodeConfig.PeerInfo peer : peers) {
                log("[P2P -> " + peer.ownerName + "] Отправка блока #" + minedBlock.getIndex() + " для синхронизации...");
                Message ack = sendP2PMessage(peer, commitMsg);
                if (ack != null && ack.isSuccess()) {
                    log("[P2P <- " + peer.ownerName + "] Цепочка и UTXO синхронизированы.");
                } else {
                    log("[P2P <- " + peer.ownerName + "] Не удалось синхронизировать блок с узлом " + peer.ownerName);
                }
            }

            return Message.response(true, String.format(
                    "Транзакция подтверждена консенсусом (голосов ЗА: %d из %d) и добавлена в блок #%d!\ntxid: %s",
                    votesFor, NodeConfig.TOTAL_NODES, minedBlock.getIndex(), tx.getTxid()));
        } else {
            tx.setStatus("REJECTED");
            blockchain.removeFromPendingPool(tx.getTxid());

            String mainReason = pickPrimaryReason(rejectionReasons, connectionErrors);
            log("[ОТКЛОНЕНО] Консенсус не достигнут. Причина: " + mainReason);
            return Message.response(false, String.format(
                    "%s (Голосов ЗА: %d из %d — недостаточно для подтверждения).",
                    mainReason, votesFor, NodeConfig.TOTAL_NODES));
        }
    }

    private String pickPrimaryReason(List<String> reasons, int connectionErrors) {
        for (String r : reasons) {
            if (r.contains("Несовпадение хеша")) return r;
        }
        for (String r : reasons) {
            if (r.contains("Некорректный UTXO")) return r;
        }
        for (String r : reasons) {
            if (r.contains("Транзакция уже существует") || r.contains("UTXO уже потрачен")) return r;
        }
        if (!reasons.isEmpty()) {
            return reasons.get(0);
        }
        if (connectionErrors > 0) {
            return "Ошибка связи с другими узлами сети";
        }
        return "Недостаточное количество голосов для подтверждения";
    }

    private Message handleP2PVoteRequest(Message request) {
        Transaction tx = request.getTransaction();
        String fromNode = request.getFromNode();
        log("[P2P <- " + fromNode + "] Получен запрос на голосование по транзакции: " + tx);

        String error = validateTransaction(tx, fromNode);
        Message reply = new Message(Message.Type.P2P_VOTE_RESPONSE);
        reply.setFromNode(ownerName);

        if (error == null) {
            blockchain.addToPendingPool(tx);
            reply.setSuccess(true);
            reply.setText("Одобрено узлом " + ownerName);
            log("[P2P -> " + fromNode + "] UTXO и хеш валидны. Голосую: ЗА");
        } else {
            reply.setSuccess(false);
            reply.setText(error);
            log("[P2P -> " + fromNode + "] Нарушение: " + error + ". Голосую: ПРОТИВ");
        }
        return reply;
    }

    private Message handleP2PCommitBlock(Message request) {
        Block block = request.getBlock();
        String fromNode = request.getFromNode();
        boolean added = blockchain.addSyncedBlock(block);

        Message ack = new Message(Message.Type.P2P_COMMIT_ACK);
        ack.setFromNode(ownerName);
        ack.setSuccess(added);

        if (added) {
            ack.setText("Блок #" + block.getIndex() + " добавлен, UTXO обновлены.");
            log("[P2P <- " + fromNode + "] Получен и добавлен блок #" + block.getIndex() +
                    " (хеш: " + block.getHash().substring(0, 16) + "...)");
        } else {
            ack.setText("Отклонение синхронизации блока #" + block.getIndex());
            log("[P2P <- " + fromNode + "] Ошибка синхронизации блока #" + block.getIndex());
        }
        return ack;
    }

    // Полная проверка транзакции по правилам UTXO и SHA-256
    private String validateTransaction(Transaction tx, String proposerNode) {
        if (tx == null) {
            return "Пустая транзакция";
        }

        // 1. Проверка хеша транзакции (txid)
        if (!tx.calculateHash().equals(tx.getTxid())) {
            return "Несовпадение хеша. Транзакция отклонена";
        }

        // 2. Проверка дубликата транзакции (и потраченных UTXO при повторе)
        if (blockchain.hasTransaction(tx.getTxid())) {
            if (!tx.isCoinbase()) {
                return "Транзакция уже существует (UTXO уже потрачен)";
            }
            return "Транзакция уже существует";
        }

        // 3. Проверка выходов
        List<UTXO> outputs = tx.getOutputs();
        if (outputs == null || outputs.isEmpty()) {
            return "Транзакция не содержит выходов";
        }

        double outputSum = 0.0;
        for (int i = 0; i < outputs.size(); i++) {
            UTXO out = outputs.get(i);
            if (out.getOutputIndex() != i) {
                return "Некорректный индекс выхода UTXO";
            }
            if (out.getAmount() <= 0) {
                return "Некорректная сумма выхода транзакции";
            }
            if (NodeConfig.getNode(out.getOwner()) == null) {
                return "Несуществующий пользователь-получатель";
            }
            outputSum += out.getAmount();
        }

        // 4. Проверка пополнения (coinbase) или обычного UTXO-перевода
        if (tx.isCoinbase()) {
            if (outputs.size() != 1) {
                return "Пополнение должно создавать ровно один UTXO";
            }
            if (!outputs.get(0).getOwner().equals(proposerNode)) {
                return "Запрещено пополнять чужой кошелёк";
            }
            return null;
        }

        // Обычный перевод: проверка входов UTXO и защита от двойной траты
        if (outputs.get(0).getOwner().equals(proposerNode)) {
            return "Попытка перевода самому себе";
        }

        Map<String, UTXO> allUtxos = blockchain.collectAllUtxos();
        Set<String> usedInThisTx = new HashSet<>();
        double inputSum = 0.0;

        for (TxInput in : tx.getInputs()) {
            String key = in.getUtxoKey();
            if (!usedInThisTx.add(key)) {
                return "Некорректный UTXO: дублирование входа внутри транзакции";
            }
            UTXO ref = allUtxos.get(key);
            if (ref == null) {
                return "Некорректный UTXO: указанный выход не существует";
            }
            if (ref.isSpent()) {
                return "UTXO уже потрачен (попытка двойной траты)";
            }
            if (!ref.getOwner().equals(proposerNode)) {
                return "Некорректный UTXO: попытка потратить чужой выход";
            }
            inputSum += ref.getAmount();
        }

        if (Math.abs(inputSum - outputSum) > EPS) {
            return "Некорректный UTXO: сумма выходов не совпадает с суммой входов";
        }

        return null;
    }

    private Message sendP2PMessage(NodeConfig.PeerInfo peer, Message message) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(peer.host, peer.port), 3000);
            socket.setSoTimeout(5000);
            try (ObjectOutputStream out = new ObjectOutputStream(socket.getOutputStream());
                 ObjectInputStream in = new ObjectInputStream(socket.getInputStream())) {
                out.writeObject(message);
                out.flush();
                return (Message) in.readObject();
            }
        } catch (Exception e) {
            return null;
        }
    }

    private void log(String message) {
        System.out.println("[" + LocalTime.now().format(TIME_FMT) + "] [Узел: " + ownerName + "] " + message);
    }
}