import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.Scanner;

public class ClientApp {
    public static void main(String[] args) {
        Scanner sc = new Scanner(System.in);

        String currentUser = chooseUser(sc);
        NodeConfig.PeerInfo serverInfo = NodeConfig.getNode(currentUser);
        System.out.println("\nПодключение к UTXO-узлу пользователя «" + currentUser + "» (" +
                serverInfo.host + ":" + serverInfo.port + ")...");

        boolean running = true;
        while (running) {
            printMenu(currentUser);
            String choice = sc.nextLine().trim();

            switch (choice) {
                case "1":
                    handleDeposit(sc, serverInfo);
                    break;
                case "2":
                    handleTransfer(sc, serverInfo, currentUser);
                    break;
                case "3":
                    handleBalance(serverInfo);
                    break;
                case "4":
                    handleGetUtxos(serverInfo);
                    break;
                case "5":
                    handleVerifyChain(serverInfo);
                    break;
                case "6":
                    handleEmulateReplay(serverInfo);
                    break;
                case "7":
                    handleEmulateTamper(sc, serverInfo);
                    break;
                case "8":
                    System.out.println("Работа клиента завершена.");
                    running = false;
                    break;
                default:
                    System.out.println("Неверная команда. Введите число от 1 до 8.");
            }
        }
        sc.close();
    }

    private static String chooseUser(Scanner sc) {
        while (true) {
            System.out.println("=== Выбор пользователя ===");
            System.out.println("1. Сергей (порт 8001)");
            System.out.println("2. Анна (порт 8002)");
            System.out.println("3. Дмитрий (порт 8003)");
            System.out.print("Выберите номер пользователя: ");
            String input = sc.nextLine().trim();

            switch (input) {
                case "1": return "Сергей";
                case "2": return "Анна";
                case "3": return "Дмитрий";
                default:
                    System.out.println("Некорректный выбор. Введите 1, 2 или 3.\n");
            }
        }
    }

    private static void printMenu(String currentUser) {
        System.out.println("\n==========================================");
        System.out.println(" Текущий пользователь: " + currentUser);
        System.out.println("==========================================");
        System.out.println("1. Пополнить свой баланс");
        System.out.println("2. Перевод другому участнику");
        System.out.println("3. Запросить свой баланс");
        System.out.println("4. Показать свои UTXO");
        System.out.println("5. Проверить целостность цепочки (техрежим)");
        System.out.println("6. Инициализировать повторную транзакцию");
        System.out.println("7. Инициализировать подделку транзакции");
        System.out.println("8. Выход");
        System.out.print("Выберите действие: ");
    }

    private static void handleDeposit(Scanner sc, NodeConfig.PeerInfo server) {
        Double amount = readAmount(sc, "Введите сумму пополнения: ");
        if (amount == null) return;

        Message req = new Message(Message.Type.CLIENT_DEPOSIT);
        req.setAmount(amount);
        sendAndPrint(server, req);
    }

    private static void handleTransfer(Scanner sc, NodeConfig.PeerInfo server, String currentUser) {
        System.out.println("Доступные участники: " + NodeConfig.getAllUserNames());
        System.out.print("Введите имя получателя: ");
        String receiver = sc.nextLine().trim();

        Double amount = readAmount(sc, "Введите сумму перевода: ");
        if (amount == null) return;

        Message req = new Message(Message.Type.CLIENT_TRANSFER);
        req.setSender(currentUser);
        req.setReceiver(receiver);
        req.setAmount(amount);
        sendAndPrint(server, req);
    }

    private static void handleBalance(NodeConfig.PeerInfo server) {
        sendAndPrint(server, new Message(Message.Type.CLIENT_BALANCE));
    }

    private static void handleGetUtxos(NodeConfig.PeerInfo server) {
        sendAndPrint(server, new Message(Message.Type.CLIENT_GET_UTXOS));
    }

    private static void handleVerifyChain(NodeConfig.PeerInfo server) {
        sendAndPrint(server, new Message(Message.Type.CLIENT_VERIFY_CHAIN));
    }

    private static void handleEmulateReplay(NodeConfig.PeerInfo server) {
        sendAndPrint(server, new Message(Message.Type.CLIENT_EMULATE_REPLAY));
    }

    private static void handleEmulateTamper(Scanner sc, NodeConfig.PeerInfo server) {
        System.out.println("Выберите тип подделки:");
        System.out.println("1. Изменить сумму существующей транзакции (несовпадение хеша)");
        System.out.println("2. Изменить получателя существующей транзакции (несовпадение хеша)");
        System.out.println("3. Подставить несуществующий UTXO (некорректный UTXO)");
        System.out.print("Ваш выбор: ");
        String modeStr = sc.nextLine().trim();

        Message req = new Message(Message.Type.CLIENT_EMULATE_TAMPER);
        switch (modeStr) {
            case "1":
                Double fakeAmount = readAmount(sc, "Введите поддельную сумму (например, 500): ");
                if (fakeAmount == null) return;
                req.setTamperMode(1);
                req.setAmount(fakeAmount);
                break;
            case "2":
                System.out.println("Доступные участники: " + NodeConfig.getAllUserNames());
                System.out.print("Введите поддельного получателя (например, Дмитрий): ");
                req.setTamperMode(2);
                req.setReceiver(sc.nextLine().trim());
                break;
            case "3":
                req.setTamperMode(3);
                req.setAmount(500.0);
                break;
            default:
                System.out.println("Некорректный выбор.");
                return;
        }
        sendAndPrint(server, req);
    }

    private static Double readAmount(Scanner sc, String prompt) {
        System.out.print(prompt);
        String raw = sc.nextLine().trim().replace(',', '.');
        try {
            return Double.parseDouble(raw);
        } catch (NumberFormatException e) {
            System.out.println("Ошибка: введите корректное число.");
            return null;
        }
    }

    private static void sendAndPrint(NodeConfig.PeerInfo server, Message request) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(server.host, server.port), 3000);
            socket.setSoTimeout(10000);

            try (ObjectOutputStream out = new ObjectOutputStream(socket.getOutputStream());
                 ObjectInputStream in = new ObjectInputStream(socket.getInputStream())) {
                out.writeObject(request);
                out.flush();
                Message response = (Message) in.readObject();
                System.out.println("\nОтвет сервера:\n" + response.getText());
            }
        } catch (Exception e) {
            System.out.println("\nОшибка связи с сервером узла «" + server.ownerName + "» (" +
                    server.host + ":" + server.port + "). Проверьте, запущен ли сервер.");
        }
    }
}
