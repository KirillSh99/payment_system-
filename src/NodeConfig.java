import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class NodeConfig {
    public static final int TOTAL_NODES = 3;
    public static final int CRITICAL_MASS = 2;

    public static class PeerInfo {
        public final String ownerName;
        public final String host;
        public final int port;

        public PeerInfo(String ownerName, String host, int port) {
            this.ownerName = ownerName;
            this.host = host;
            this.port = port;
        }

        @Override
        public String toString() {
            return ownerName + " (" + host + ":" + port + ")";
        }
    }

    private static final Map<String, PeerInfo> NODES = new LinkedHashMap<>();

    static {
        NODES.put("Сергей", new PeerInfo("Сергей", "localhost", 8001));
        NODES.put("Анна", new PeerInfo("Анна", "localhost", 8002));
        NODES.put("Дмитрий", new PeerInfo("Дмитрий", "localhost", 8003));
    }

    public static PeerInfo getNode(String ownerName) {
        return NODES.get(ownerName);
    }

    public static List<PeerInfo> getPeersFor(String ownerName) {
        List<PeerInfo> peers = new ArrayList<>();
        for (PeerInfo info : NODES.values()) {
            if (!info.ownerName.equals(ownerName)) {
                peers.add(info);
            }
        }
        return peers;
    }

    public static List<String> getAllUserNames() {
        return new ArrayList<>(NODES.keySet());
    }

    public static String normalizeUserName(String input) {
        if (input == null) return null;
        String trimmed = input.trim();
        for (String name : NODES.keySet()) {
            if (name.equalsIgnoreCase(trimmed)) {
                return name;
            }
        }
        return null;
    }
}