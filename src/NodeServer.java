import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

public class NodeServer {
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");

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
        log("Запуск сервера-узла пользователя «" + ownerName + "» на порту " + port);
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
        double amount = request.getAmount();
        log("[КЛИЕНТ] Запрос на пополнение баланса на сумму: " + amount);

        if (amount <= 0) {
            return Message.response(false, "Ошибка: Сумма пополнения должна быть больше 0.");
        }

        Transaction tx = new Transaction("System", ownerName, amount);
        return proposeAndReachConsensus(tx, false);
    }

    private Message handleClientTransfer(Message request) {
        String receiver = NodeConfig.normalizeUserName(request.getReceiver());
        double amount = request.getAmount();
        log("[КЛИЕНТ] Запрос на перевод: " + ownerName + " -> " + request.getReceiver() + " : " + amount);

        if (receiver == null) {
            return Message.response(false, "Ошибка: Пользователь «" + request.getReceiver() + "» не существует. Доступны: " + NodeConfig.getAllUserNames());
        }
        if (receiver.equals(ownerName)) {
            return Message.response(false, "Ошибка: Попытка перевода самому себе запрещена.");
        }
        if (amount <= 0) {
            return Message.response(false, "Ошибка: Сумма перевода должна быть больше 0.");
        }

        double currentBalance = blockchain.getBalance(ownerName);
        if (currentBalance < amount) {
            log("[ОТКЛОНЕНО ЛОКАЛЬНО] Недостаточно средств. Баланс: " + currentBalance + ", требуется: " + amount);
            return Message.response(false, String.format("Ошибка: Недостаточно средств (текущий баланс: %.2f).", currentBalance));
        }

        Transaction tx = new Transaction(ownerName, receiver, amount);
        return proposeAndReachConsensus(tx, false);
    }

    private Message handleClientBalance() {
        double balance = blockchain.getBalance(ownerName);
        log("[КЛИЕНТ] Запрос баланса пользователя «" + ownerName + "»: " + balance);
        Message resp = Message.response(true, String.format("Текущий баланс пользователя «%s»: %.2f", ownerName, balance));
        resp.setBalance(balance);
        return resp;
    }

    private Message handleClientVerifyChain() {
        boolean valid = blockchain.isChainValid();
        int count = blockchain.getBlockCount();
        String lastHash = blockchain.getLastBlockHash();
        log("[КЛИЕНТ] Техническая проверка целостности цепочки: " + (valid ? "ВАЛИДНА" : "НАРУШЕНА"));
        String text = String.format(
                "Целостность локальной цепочки: %s\nКоличество блоков: %d\nХеш последнего блока: %s",
                valid ? "ВАЛИДНА (OK)" : "НАРУШЕНА (ОШИБКА)", count, lastHash);
        return Message.response(valid, text);
    }

    private Message handleClientEmulateReplay() {
        log("[КЛИЕНТ / ВИЗАНТИЙСКИЙ СЦЕНАРИЙ] Запрос на эмуляцию повторной транзакции.");
        Transaction existing = blockchain.getLatestTransactionForEmulation();
        if (existing == null) {
            return Message.response(false, "Ошибка: В блокчейне ещё нет подтверждённых транзакций для повтора. Сначала выполните транзакцию.");
        }

        Transaction replayTx = existing.createExactCopy();
        log("[ЭМУЛЯЦИЯ ПОВТОРА] Повторная рассылка уже существующей транзакции: " + replayTx);
        return proposeAndReachConsensus(replayTx, true);
    }

    private Message handleClientEmulateTamper(Message request) {
        double fakeAmount = request.getAmount();
        log("[КЛИЕНТ / ВИЗАНТИЙСКИЙ СЦЕНАРИЙ] Запрос на эмуляцию подделки транзакции (новая сумма: " + fakeAmount + ").");

        if (fakeAmount <= 0) {
            return Message.response(false, "Ошибка: Поддельная сумма должна быть больше 0.");
        }

        Transaction existing = blockchain.getLatestTransactionForEmulation();
        if (existing == null) {
            return Message.response(false, "Ошибка: В блокчейне ещё нет транзакций для подделки. Сначала выполните транзакцию.");
        }
        if (Double.compare(existing.getAmount(), fakeAmount) == 0) {
            return Message.response(false, "Ошибка: Укажите сумму, отличную от исходной (" + existing.getAmount() + "), чтобы эмулировать подделку.");
        }

        Transaction tamperedTx = existing.createTamperedCopy(fakeAmount);
        log("[ЭМУЛЯЦИЯ ПОДДЕЛКИ] Исходная сумма " + existing.getAmount() + " изменена на " + fakeAmount +
                " с сохранением старого хеша: " + tamperedTx.getHash().substring(0, 12) + "...");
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
                blockchain.removeFromPendingPool(tx.getId());
                log("[ГОЛОСОВАНИЕ] Локальная проверка не пройдена: " + localError);
                return Message.response(false, "Ошибка: " + localError);
            }
            votesFor = 1;
            log("[ГОЛОСОВАНИЕ] Узел «" + ownerName + "» проверил транзакцию и голосует: ЗА (1/" + NodeConfig.TOTAL_NODES + ")");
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
            log("[МАЙНИНГ] Блок #" + minedBlock.getIndex() + " успешно намайнен (nonce=" + minedBlock.getNonce() +
                    ", хеш=" + minedBlock.getHash().substring(0, 16) + "...)");

            Message commitMsg = new Message(Message.Type.P2P_COMMIT_BLOCK);
            commitMsg.setFromNode(ownerName);
            commitMsg.setBlock(minedBlock);

            for (NodeConfig.PeerInfo peer : peers) {
                log("[P2P -> " + peer.ownerName + "] Отправка блока #" + minedBlock.getIndex() + " для синхронизации...");
                Message ack = sendP2PMessage(peer, commitMsg);
                if (ack != null && ack.isSuccess()) {
                    log("[P2P <- " + peer.ownerName + "] Цепочка синхронизирована.");
                } else {
                    log("[P2P <- " + peer.ownerName + "] Не удалось синхронизировать блок с узлом " + peer.ownerName);
                }
            }

            return Message.response(true, String.format(
                    "Транзакция подтверждена консенсусом (голосов ЗА: %d из %d) и добавлена в блок #%d!",
                    votesFor, NodeConfig.TOTAL_NODES, minedBlock.getIndex()));
        } else {
            tx.setStatus("REJECTED");
            blockchain.removeFromPendingPool(tx.getId());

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
            if (r.contains("Транзакция уже существует")) return r;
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
            log("[P2P -> " + fromNode + "] Проверка пройдена. Голосую: ЗА");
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
            ack.setText("Блок #" + block.getIndex() + " добавлен.");
            log("[P2P <- " + fromNode + "] Получен и добавлен блок #" + block.getIndex() +
                    " (хеш: " + block.getHash().substring(0, 16) + "...)");
        } else {
            ack.setText("Отклонение синхронизации блока #" + block.getIndex());
            log("[P2P <- " + fromNode + "] Ошибка синхронизации блока #" + block.getIndex());
        }
        return ack;
    }

    private String validateTransaction(Transaction tx, String proposerNode) {
        if (tx == null) {
            return "Пустая транзакция";
        }

        String recalculatedHash = tx.calculateHash();
        if (!recalculatedHash.equals(tx.getHash())) {
            return "Несовпадение хеша. Транзакция отклонена";
        }

        Transaction existingById = blockchain.findTransactionById(tx.getId());
        if (existingById != null) {
            if (!existingById.getHash().equals(tx.getHash())) {
                return "Несовпадение хеша. Транзакция отклонена";
            }
            return "Транзакция уже существует";
        }
        if (blockchain.hasTransactionHash(tx.getHash())) {
            return "Транзакция уже существует";
        }

        // 3. Проверка суммы и участников
        if (tx.getAmount() <= 0) {
            return "Некорректная сумма транзакции";
        }
        if (NodeConfig.getNode(tx.getReceiver()) == null) {
            return "Несуществующий пользователь-получатель";
        }

        if ("System".equals(tx.getSender())) {
            if (!tx.getReceiver().equals(proposerNode)) {
                return "Запрещено пополнять чужой кошелёк";
            }
        } else {
            if (NodeConfig.getNode(tx.getSender()) == null) {
                return "Несуществующий пользователь-отправитель";
            }
            if (tx.getSender().equals(tx.getReceiver())) {
                return "Попытка перевода самому себе";
            }
            if (!tx.getSender().equals(proposerNode)) {
                return "Запрещено выполнять перевод от имени другого пользователя";
            }
            double senderBalance = blockchain.getBalance(tx.getSender());
            if (senderBalance < tx.getAmount()) {
                return "Недостаточно средств у отправителя";
            }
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