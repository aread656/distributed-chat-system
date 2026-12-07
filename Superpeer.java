import java.net.InetAddress;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@SuppressWarnings({"CallToPrintStackTrace", "UseSpecificCatch", "UnnecessaryReturnStatement"})
public class Superpeer extends Node
{
    private final List<RemoteNode> nodes = new ArrayList<>();
    private final Map<String,Message> messageList = new ConcurrentHashMap<>();
    private final Map<String,Integer> missedPongs = new ConcurrentHashMap<>();
    private volatile String awaitingPongFrom;
    private volatile boolean childPongReceived;
    private volatile boolean superpeerPongReceived;

    public Superpeer(String ip, int port, String username)
    {
        super(ip,port,username);
        this.superpeer = new RemoteNode();
        this.superpeer.address = ip;
        this.superpeer.port = port;
        this.superpeer.username = username;
    }
    public void addNode(String ip, int port, String username)
    {
        for (RemoteNode rn : nodes){
            if (rn.address.equalsIgnoreCase(ip) && rn.port == port){
                return;
            }
        }
        RemoteNode node = new RemoteNode();
        node.address = ip;
        node.port = port;
        node.username = username;
        nodes.add(node);
        System.out.println("Registered node " + username + " on " + ip + ":" + port);
    }

    private void notifyRemoval(String ip, int nodePort) {
        for (RemoteNode node : new ArrayList<>(nodes)) {
            send(new Message(node.address, node.port, "remove " + ip + " " + nodePort));
        }
    }

    @Override
    //AI assisted
    public void heartbeat(){
        System.out.println("Heartbeat thread running...");
        while (true){
            if (nodes.isEmpty() && knownSuperpeers.isEmpty()){
                try { Thread.sleep(15000); }
                catch (InterruptedException ie) { Thread.currentThread().interrupt(); return; }
                continue;
            }
            for (RemoteNode n : new ArrayList<>(nodes)){
                String key = n.address.toLowerCase() + ":" + n.port;
                childPongReceived = false;
                awaitingPongFrom = key;
                send(new Message(n.address, n.port, "ping " + port));
                try { Thread.sleep(15000); }
                catch (InterruptedException ie) { Thread.currentThread().interrupt(); return; }
                awaitingPongFrom = null;

                if (childPongReceived){
                    missedPongs.remove(key);
                    continue;
                }

                int missed = missedPongs.merge(key, 1, Integer::sum);
                System.out.printf("No response from child %s. Missed heartbeats: %d%n", n.username, missed);
                if (missed >=3){
                    nodes.remove(n);
                    remotenodes.removeIf(rn -> rn.address.equalsIgnoreCase(n.address) && rn.port == n.port);
                    missedPongs.remove(key);
                    System.out.println("Removed unresponsive node " + n.username + " at " + n.address + ":" + n.port);
                    notifyRemoval(n.address, n.port);
                    for (RemoteNode sp : knownSuperpeers){
                        send(new Message(sp.address, sp.port, "remove " + n.address + " " + n.port));
                    }
                    for(RemoteNode rn:nodes){
                        send(new Message(rn.address,rn.port,"removenode "+n.address+" "+n.port));
                    }
                }
            }
            for (RemoteNode sp:knownSuperpeers){
                String key = sp.address.toLowerCase()+":"+sp.port;
                superpeerPongReceived = false;
                awaitingPongFrom = key;
                send(new Message(sp.address,sp.port,"ping "+port));
                try{Thread.sleep(15000);}
                catch(InterruptedException ie){Thread.currentThread().interrupt(); return;}
                awaitingPongFrom = null;

                if (superpeerPongReceived){
                    missedPongs.remove(key);
                }else{
                    int missed = missedPongs.merge(key, 1, Integer::sum);
                    System.out.printf("No response from child %s. Missed heartbeats: %d%n", sp.username, missed);
                    if (missed >=3){
                        knownSuperpeers.remove(sp);
                        remotenodes.removeIf(rn -> rn.address.equalsIgnoreCase(sp.address) && rn.port == sp.port);
                        missedPongs.remove(key);
                        System.out.println("Removed unresponsive node " + sp.username + " at " + sp.address + ":" + sp.port);
                        notifyRemoval(sp.address, sp.port);
                        for(RemoteNode rn:nodes){
                            send(new Message(rn.address,rn.port,"removesuperpeer "+sp.address+" "+sp.port));
                        }
                    }
                }
            }
            send(new Message(address,port,"synchistories"));
        }
    }

    @Override
    public void network(String remoteip, String line)
    {
        super.network(remoteip, line);
        // The base handler rejects malformed and duplicate packets. Do not route them.
        if (!networkMessageAccepted) return;
        // Strip the message ID before parsing the sender name and command.
        if (line.startsWith("(")) {
            int idEnd = line.indexOf(") ");
            if (idEnd > 1) line = line.substring(idEnd + 2);
        }
        int separator = line.indexOf(": ");
        if (separator < 0)
        {
            System.out.println("Ignoring packet without a username from " + remoteip);
            return;
        }
        String message = line.substring(separator + 2);
        String originalSender = line.substring(0, separator);
        String[] cmd = message.split(" ");
        if (cmd[0].equalsIgnoreCase("pong") && cmd.length == 2) {
            String pongKey = remoteip.toLowerCase() + ":" + cmd[1];
            if (pongKey.equals(awaitingPongFrom)) {
                childPongReceived = true;
                superpeerPongReceived = true;
            }
        }
        // Tells the superpeer when an ordinary node wishes to join.
        if (cmd[0].equalsIgnoreCase("register")){
            if (cmd.length != 3) return;
            else{
                try{
                    int r_port = parsePort(cmd[1]);
                    String r_username = cmd[2];
                    addNode(remoteip, r_port, r_username);
                    Message msg = new Message(remoteip, r_port, "registerresponse " + port + " " + username);
                    send(msg);
                    // need to send chat history to the new node
                    //send(new Message(this.address,this.port,"synchistories"));
                    sendHistory(remoteip, r_port);
                }catch(Exception e){
                    e.printStackTrace();
                }
            }
        }else if (cmd[0].equalsIgnoreCase("countnodes")){
            if (cmd.length != 2){return;}
            int count = nodes.size();
            int r_port = parsePort(cmd[1]);
            Message msg = new Message(remoteip, r_port, "countnodes "+count);
            send(msg);
        }else if (cmd[0].equalsIgnoreCase("connectsuperpeer")){
            if (cmd.length != 4){return;}
            else{
                RemoteNode rn = new RemoteNode();
                rn.address = cmd[1];
                rn.port = parsePort(cmd[2]);
                rn.username = cmd[3];
                knownSuperpeers.add(rn);
                System.out.println("Registered superpeer " + rn.username + ", " + rn.address + ":" + rn.port);
                Message msg = new Message(rn.address, rn.port,
                        "connectsuperpeerresponse " + address + " " + port + " " + username);
                send(msg);
            }
        }else if (cmd[0].equalsIgnoreCase("connectsuperpeerresponse")){
            if (cmd.length != 4) return;
            RemoteNode rn = new RemoteNode();
            rn.address = cmd[1];
            rn.port = parsePort(cmd[2]);
            rn.username = cmd[3];
            knownSuperpeers.add(rn);
            System.out.println("Connected to superpeer " + rn.username + ", " + rn.address + ":" + rn.port);
        }else if (cmd[0].equalsIgnoreCase("receive")){
            // superpeer IP and port, target IP and port, message, and superpeer username.
            String[] receiveParts = message.split("\\s+", 4);
            if (receiveParts.length < 4) return;
            else{
                String r_ip = getAbsoluteAddress(receiveParts[1]);
                int r_port = parsePort(receiveParts[2]);
                String data = receiveParts[3];
                System.out.println(originalSender + ": " + data);
                if (r_ip.equalsIgnoreCase(this.address) && r_port == this.port){
                    Message msg = new Message(address, port, data, originalSender, networkMessageID,
                            networkMessageTime, networkMessageLogicalTime);
                    messageList.putIfAbsent(msg.getId(), msg);
                }else{
                    for (RemoteNode node : nodes){
                        if (node.address.equalsIgnoreCase(r_ip) && node.port == r_port){
                            Message msg = new Message(node.address, node.port, data, originalSender,
                                    networkMessageID, networkMessageTime, networkMessageLogicalTime);
                            send(msg);
                            messageList.putIfAbsent(msg.getId(),msg);
                        }
                    }
                    for (RemoteNode sp : knownSuperpeers){
                        Message msg = new Message(sp.address, sp.port,
                                "broadcast " + r_ip + " " + r_port + " " + data, originalSender,
                                networkMessageID, networkMessageTime, networkMessageLogicalTime);
                        send(msg);
                        messageList.putIfAbsent(msg.getId(),msg);
                    }
                }
            }
        }else if (cmd[0].equalsIgnoreCase("broadcast")){
            if (cmd.length < 4) return;
            String r_ip = getAbsoluteAddress(cmd[1]);
            int r_port = parsePort(cmd[2]);
            String data = msgArgsToString(cmd, 3);
            if (r_ip.equalsIgnoreCase(this.address) && r_port == this.port){
                Message msg = new Message(this.address, this.port, data, originalSender, networkMessageID,
                        networkMessageTime, networkMessageLogicalTime);
                System.out.println(data);
                messageList.putIfAbsent(msg.getId(), msg);
            } else {
                for (RemoteNode node : nodes){
                    if (node.address.equalsIgnoreCase(r_ip) && node.port == r_port){
                        Message msg = new Message(node.address, node.port, data, originalSender,
                                networkMessageID, networkMessageTime, networkMessageLogicalTime);
                        send(msg);
                        messageList.putIfAbsent(msg.getId(),msg);
                    }
                }
                for (RemoteNode sp : knownSuperpeers){
                    Message msg = new Message(sp.address, sp.port,
                            "broadcast " + r_ip + " " + r_port + " " + data,
                            originalSender, networkMessageID, networkMessageTime, networkMessageLogicalTime);
                    send(msg);
                    messageList.putIfAbsent(msg.getId(),msg);
                }
            }
        }else if (cmd[0].equalsIgnoreCase("remove")){
            if (cmd.length != 3) return;
            String r_ip = getAbsoluteAddress(cmd[1]);
            int r_port;
            try {
                r_port = parsePort(cmd[2]);
            } catch (NumberFormatException mfe) {
                return;
            }
            for (java.util.Iterator<RemoteNode> it = nodes.iterator(); it.hasNext();){
                RemoteNode n = it.next();
                if (n.address.equalsIgnoreCase(r_ip) && n.port == r_port){
                    it.remove();
                    missedPongs.remove(n.address.toLowerCase() + ":" + n.port);
                    System.out.println("Removed node " + n.username + " at " + n.address + ":" + r_port);
                }
                send(new Message(n.address,n.port,"removenode "+r_ip+" "+r_port));
            }
            for (java.util.Iterator<RemoteNode> it = remotenodes.iterator(); it.hasNext();){
                RemoteNode n = it.next();
                if (n.address.equalsIgnoreCase(r_ip) && n.port == r_port){
                    it.remove();
                }
            }
            notifyRemoval(r_ip, r_port);
            for (RemoteNode sp:knownSuperpeers){
                Message msg = new Message(sp.address, sp.port, "remove " + r_ip + " " + r_port,
                        sp.username, networkMessageID, networkMessageTime, networkMessageLogicalTime);
                send(msg);
            }
        }else if (cmd[0].equalsIgnoreCase("gethistory")){
            if (cmd.length != 3){System.out.println("Usage: gethistory remoteip remoteport");}
            else{
                String r_ip = getAbsoluteAddress(cmd[1]);
                int r_port = parsePort(cmd[2]);
                StringBuilder history = new StringBuilder();
                for (Message msg:messageList.values()){
                    history.append(msg.getId()).append("|").append(msg.getTime()).append("|")
                    .append(msg.getSender().username).append("|").append(msg.getData())
                    .append("|").append(msg.getLogicalTime()).append("\n");
                }
                send(new Message(r_ip,r_port,"gethistoryresponse "+history));
            }
        }else if (cmd[0].equalsIgnoreCase("gethistoryresponse")){
            String history = message.substring("gethistoryresponse ".length());
            String[] messages = history.split("\n");
            for (String msg:messages){
                String[] parts = msg.split("\\|",5);
                if (parts.length != 5){return;}
                String id = parts[0];
                Instant time = Instant.parse(parts[1]);
                String sender = parts[2];
                String data = parts[3];
                long lTime = Long.parseLong(parts[4]);
                Message new_msg = new Message(address,port,data,sender,id,time,lTime);
                new_msg.setType(data.startsWith("reaction|")
                        ? MessageEnum.REACTION : MessageEnum.CHAT);
                messageList.putIfAbsent(id,new_msg);
                System.out.println(new_msg);
            }
        }else if (cmd[0].equalsIgnoreCase("synchistories")){
            for (RemoteNode sp:knownSuperpeers){
                send(new Message(sp.address,sp.port,"gethistory "+address+" "+port));
            }
        }else if (cmd[0].equalsIgnoreCase("sendsuperpeers")){
            if (cmd.length != 3){return;}
            String r_ip = getAbsoluteAddress(cmd[1]);
            int r_port = parsePort(cmd[2]);
            sendKnownSuperpeers(r_ip, r_port);
        }else if (cmd[0].equalsIgnoreCase("getnodes")){
            if (cmd.length!=3){return;}
            String r_ip = getAbsoluteAddress(cmd[1]);
            int r_port = parsePort(cmd[2]);
            sendKnownNodes(r_ip, r_port);
        }else if (cmd[0].equalsIgnoreCase("broadcastall")){
            if (cmd.length < 2) return;
            String data = message.substring("broadcastall ".length());
            Message original = new Message(address,port,data,originalSender,networkMessageID,networkMessageTime,networkMessageLogicalTime);
            original.setType(data.startsWith("reaction|")
                    ? MessageEnum.REACTION : MessageEnum.CHAT);
            System.out.println(formatMessage(original));
            messageList.putIfAbsent(original.getId(), original);
            String nodeData = data.startsWith("reaction|") ? data : "chat " + data;
            for (java.util.Iterator<RemoteNode> it = nodes.iterator(); it.hasNext();){
                RemoteNode n = it.next();
                send(new Message(n.address,n.port,nodeData,originalSender,networkMessageID,networkMessageTime,networkMessageLogicalTime));
            }
            for (java.util.Iterator<RemoteNode> it = knownSuperpeers.iterator(); it.hasNext();){
                RemoteNode n = it.next();
                send(new Message(n.address,n.port,"broadcastall "+data,originalSender,networkMessageID,networkMessageTime,networkMessageLogicalTime));
            }
        }
    }
    @Override
    public void keyboard(String line)
    {
        super.keyboard(line);
        String[] parts = line.split(" ");
        if (parts[0].equalsIgnoreCase("connectsuperpeer")){
            if (parts.length != 3){System.out.println("Usage: connectsuperpeer superpeerip supperpeerport");}
            else{
                String r_ip = parts[1];
                int r_port = parsePort(parts[2]);
                Message msg = new Message(r_ip, r_port,
                        "connectsuperpeer " + address + " " + port + " " + username);
                send(msg);
            }
        }else if (parts[0].equalsIgnoreCase("gethistory")){
            if (parts.length != 1){System.out.println("Usage: gethistory");}
            else{
                System.out.println("Getting history...");
                for(Message msg:messageList.values()){
                    System.out.println(msg);
                }
            }
        }else if (parts[0].equalsIgnoreCase("synchistories")){
            for (RemoteNode sp:knownSuperpeers){
                send(new Message(sp.address,sp.port,"gethistory "+address+" "+port));
            }
        }
    }

    @Override
    protected void printHelp()
    {
        super.printHelp();
        System.out.println("  connectsuperpeer <ip> <port>           Connect to another superpeer");
        System.out.println("  gethistory                              Print this superpeer's chat history");
        System.out.println("  synchistories                           Synchronize history with known superpeers");
    }

    public void sendHistory(String remoteip, int remoteport)
    {
        StringBuilder history = new StringBuilder();
        for (Message msg:messageList.values()){
            history.append(msg.getId()).append("|")
               .append(msg.getTime()).append("|")
               .append(msg.getSender().username).append("|")
               .append(msg.getData()).append("|")
               .append(msg.getLogicalTime()).append("\n");
        }
        send(new Message(remoteip, remoteport, "nodehistoryresponse " + history));
    }

    @Override
    //AI assisted
    public List<Message> getMessageList()
    {
        List<Message> sorted = new ArrayList<>(messageList.values());
        sorted.sort((m1, m2) -> {
            int result = Long.compare(m1.getLogicalTime(), m2.getLogicalTime());
            return result == 0 ? m1.getId().compareTo(m2.getId()) : result;
        });
        return sorted;
    }

    public void sendKnownSuperpeers(String remoteip, int remoteport){
        StringBuilder knownSpeers = new StringBuilder();
        for (RemoteNode sp:knownSuperpeers){
            knownSpeers.append(sp.getAddress()).append("|").append(sp.getPort())
            .append("|").append(sp.getUsername()).append("\n");
        }
        send(new Message(remoteip, remoteport, "sendsuperpeersresponse " + knownSpeers));
    }
    public void sendKnownNodes(String remoteip, int remoteport){
        StringBuilder knownNodes = new StringBuilder();
        for (RemoteNode rn:remotenodes){
            knownNodes.append(rn.getAddress()).append("|").append(rn.getPort())
            .append("|").append(rn.getUsername()).append("\n");
        }
        send(new Message(remoteip, remoteport, "getnodesresponse "+knownNodes));
    }

    public void listNodes()
    {
        for (RemoteNode rn : nodes){
            System.out.println("Node "+rn.username+": " + rn.address + ":" + rn.port);
        }
    }

    public static void main(String[] args)
    {
        try{
            String ip = InetAddress.getLocalHost().getHostAddress();
            int port = Integer.parseInt(args[0]);
            String username = args[1];
            Superpeer speer = new Superpeer(ip,port,username);
            speer.start();
        }catch (Exception e){
            e.printStackTrace();
        }
    }
}
