import java.io.Serializable;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Scanner;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

@SuppressWarnings({"CallToPrintStackTrace", "UseSpecificCatch"})
public class Node
{
    // Variables and containers
    public String id = UUID.randomUUID().toString();
    public int port = 5000;
    public String address;
    public String username;
    public volatile RemoteNode superpeer;
    public KeyboardListener klistener;
    public NetworkListener nlistener;
    public List<RemoteNode> remotenodes = new ArrayList<>();
    protected final List<Message> messageList = Collections.synchronizedList(new ArrayList<>());
    public final Set<String> seenMessageIDs = Collections.synchronizedSet(new HashSet<>());
    public long logicalTime;
    public final Set<RemoteNode> knownSuperpeers = Collections.synchronizedSet(new HashSet<>());
    public volatile int lastSuperpeerPong = 0;
    private volatile boolean superpeerPongReceived;
    private volatile int percentagePacketsLost = 0;

    // Inner Classes
    public class RemoteNode implements Serializable{
        public String address;
        public int port;
        public String username;

        public RemoteNode(){}

        public RemoteNode(String address, int port, String username){
            this.address = address;
            this.port = port;
            this.username = username;
        }

        public String getAddress(){
            return address;
        }
        public int getPort(){
            return port;
        }
        public String getUsername(){
            return username;
        }
        @Override
        public String toString(){
            return username + " at " + address+":"+port;
        }
    }

    public class Message implements Serializable{
        private final String id;
        private final Instant time;
        private final RemoteNode sender;
        private final RemoteNode recipient;
        private final String data;
        private final long logicalTime;
        private MessageEnum type;

        public Message(String remoteip, int remoteport, String data){
            this(remoteip, remoteport, data, username, null, null, nextLogicalTime());
        }

        public Message(String remoteip, int remoteport, String data, String senderUsername){
            this(remoteip, remoteport, data, senderUsername, null, null, nextLogicalTime());
        }

        public Message(String remoteip, int remoteport, String data,
                    String senderUsername, String messageID){
            this(remoteip, remoteport, data, senderUsername, messageID, null, nextLogicalTime());
        }

        public Message(String remoteip, int remoteport, String data, String senderUsername,
                    String messageID, Instant messageTime, long logicalTime){
            this.id = messageID == null || messageID.isBlank()
                    ? UUID.randomUUID().toString() : messageID;

            this.time = messageTime == null ? Instant.now() : messageTime;

            this.sender = new RemoteNode(); 
            this.sender.address = address;
            this.sender.port = port;
            this.sender.username = senderUsername;

            this.recipient = new RemoteNode();
            this.recipient.address = getAbsoluteAddress(remoteip);
            this.recipient.port = remoteport;

            this.data = data;

            this.logicalTime = logicalTime;
            if(this.data.startsWith("register ") || this.data.startsWith("add ") || this.data.startsWith("remove ")){
                this.type = MessageEnum.ADMIN;
            }else if(this.data.startsWith("reaction|")){
                this.type = MessageEnum.REACTION;
            }
            else{
                this.type = MessageEnum.SYSTEM;
            }
        }

        public String getId() {return id;}
        public Instant getTime(){return time;}
        public RemoteNode getRecipient() {return recipient;}
        public RemoteNode getSender() {return sender;}
        public String getData() {return data;}
        public long getLogicalTime() {return logicalTime;}
        public MessageEnum getType() {return type;}
        public void setType(MessageEnum type) {this.type = type;}
        @Override
        public String toString() {return "[" + time + "] " + sender.username + ": " + data + " (id=" + id + ")";}
    }

    public class KeyboardListener extends Thread
    {
        private Node node = null;
        public KeyboardListener(Node n){
            node = n;
        }
        @Override
        public void run()
        {
            try{
                System.out.println("Starting keyboard listener");
                Scanner sc = new Scanner(System.in);
                while(true)
                {
                    String line = sc.nextLine();
                    try {
                        node.keyboard(line);
                    } catch (RuntimeException invalidCommand) {
                        System.out.println("Invalid command arguments. Check the command usage.");
                    }
                }
            }catch (NoSuchElementException nsee){
                System.out.println("Node has been closed");
                try {
                    if (superpeer == null) return;
                    String ip;
                    try (DatagramSocket routeSocket = new DatagramSocket()) {
                        routeSocket.connect(InetAddress.getByName(superpeer.address), superpeer.port);
                        ip = routeSocket.getLocalAddress().getHostAddress();
                    }
                    send(new Message(superpeer.address, superpeer.port, "remove " + ip + " " + port));
                } catch (Exception e) {
                    e.printStackTrace();
                }
            }
        }
    }

    public class NetworkListener extends Thread{
        private Node node = null;
        public NetworkListener(Node n)
        {
            node = n;
        }
        @Override
        public void run()
        {
            System.out.println("Starting network listener on port " + node.port);
            try
            {
                DatagramSocket socket = new DatagramSocket(node.port);
                DatagramPacket packet;
                while(true)
                {
                    byte[] receive = new byte[65535];
                    packet = new DatagramPacket(receive, receive.length);
                    socket.receive(packet); // blocking call
                    String remoteip = packet.getAddress().toString().substring(1);
                    int remoteport = packet.getPort();
                    String data = new String(packet.getData(), packet.getOffset(), packet.getLength());
                    node.network(remoteip, data);
                }
            }
            catch(Exception e)
            {
                e.printStackTrace();
            }
        }

        public String ByteToString(byte[] a)
        {
            if (a==null) return null;
            StringBuilder ret = new StringBuilder();
            int i=0;
            while(a[i]!=0)
            {
                ret.append((char)a[i]);
                i++;
            }
            return ret.toString();
        }
    }

    public Node(String ip, int port, String username){
        this.address = ip;
        this.port = port;
        this.username = username;
    }

    public String getAbsoluteAddress(String dst){
        if (dst == null) return null;
        try {
            InetAddress resolved = InetAddress.getByName(dst);
            InetAddress local = InetAddress.getByName(address);
            if (resolved.isLoopbackAddress() && !local.isLoopbackAddress()) {
                return local.getHostAddress();
            }
        } catch (UnknownHostException uhe) {
            return null;
        }
        return dst;
    }

    // Main method
    public static void main(String[] args){
        try{
            String ip = InetAddress.getLocalHost().getHostAddress();
            if (args.length != 2){
                System.out.println("Usage: java Node <port> <username>");
                return;
            }
            int port = Integer.parseInt(args[0]);
            String username = args[1];
            Node node = new Node(ip,port,username);
            node.start();
        }catch (UnknownHostException uhe){
            uhe.printStackTrace();
        }catch(Exception e){
            e.printStackTrace();
        }
    }

    public void start(){
        start(true);
    }

    /** Starts the UDP node, optionally leaving user input to a GUI. */
    public void start(boolean startKeyboardListener){
        System.out.println("Node starting on port "+port);
        if (startKeyboardListener){
            klistener = new KeyboardListener(this);
            klistener.start();
        }
        nlistener = new NetworkListener(this);
        nlistener.start();
        Thread heartbeat = new Thread(this::heartbeat, "superpeer-heartbeat-" + port);
        heartbeat.start();
    }

    public void heartbeat(){
        System.out.println("Heartbeat thread running...");
        while (true){
            RemoteNode currentSuperpeer = superpeer;
            if (currentSuperpeer != null && !(currentSuperpeer.port == port && currentSuperpeer.address.equalsIgnoreCase(address))){
                superpeerPongReceived = false;
                send(new Message(currentSuperpeer.address,currentSuperpeer.port,"ping "+port));
                try{
                    Thread.sleep(15000);
                }catch (InterruptedException ex) {
                    System.getLogger(Node.class.getName()).log(System.Logger.Level.ERROR, (String) null, ex);
                }
                if (superpeerPongReceived == true){
                    lastSuperpeerPong=0;
                    send(new Message(currentSuperpeer.getAddress(),currentSuperpeer.getPort(), "sendsuperpeers "+address+" "+port));
                    send(new Message(currentSuperpeer.getAddress(),currentSuperpeer.getPort(), "getnodes "+address+" "+port));
                }
                else {
                    lastSuperpeerPong++;
                    System.out.printf("No superpeer response. Pings since last response: %d\n",lastSuperpeerPong);
                }
            }else{
                try{
                    Thread.sleep(15000);
                } catch (InterruptedException ex) {
                    System.getLogger(Node.class.getName()).log(System.Logger.Level.ERROR, (String) null, ex);
                }
            }
            if (lastSuperpeerPong > 5){
                boolean success = reconnectSuperpeer();
                if (!success){break;}
            }
        }
    }

    public Integer parsePort(String value)
    {
        try{
            int parsed = Integer.parseInt(value);
            return parsed >= 1 && parsed <= 65535 ? parsed : null;
        }catch (NumberFormatException invalidPort){
            return null;
        }
    }

    private Integer parseMessageCount(String value)
    {
        try{
            int parsed = Integer.parseInt(value);
            return parsed >= 0 ? parsed : null;
        }catch (NumberFormatException invalidCount){
            return null;
        }
    }

    public void keyboard(String line)
    {
        if (line == null || line.isBlank()) return;
        System.out.println("K> "+line);
        String[] cmd = line.trim().split("\\s+");
        if (cmd[0].equalsIgnoreCase("help"))
        {
            printHelp();
        }
        else if (cmd[0].equalsIgnoreCase("hello"))
        {
            System.out.println("Hello back to you good sir!");
        }
        else if (cmd[0].equalsIgnoreCase("send"))
        {
            String[] sendParts = line.trim().split("\\s+", 4);
            if (sendParts.length < 4) System.out.println("Usage: send remoteip remoteport message");
            else
            {
                String remoteip = getAbsoluteAddress(sendParts[1]);
                Integer remoteport = parsePort(sendParts[2]);
                if (remoteport == null){
                    System.out.println("Invalid port. Use a number from 1 to 65535.");
                    return;
                }
                String data = sendParts[3];
                Message msg = new Message(remoteip,remoteport,data);
                messageList.add(msg);
                sendToSuperpeer(msg);
            }
        }
        else if (cmd[0].equalsIgnoreCase("ping"))
        {
            if (cmd.length != 3) System.out.println("Usage: ping remoteip remoteport");
            else
            {
                String remoteip = getAbsoluteAddress(cmd[1]);
                Integer remoteport = parsePort(cmd[2]);
                if (remoteport == null){
                    System.out.println("Invalid port. Use a number from 1 to 65535.");
                    return;
                }
                String data = "ping "+port;
                send(new Message(remoteip, remoteport, data));

                data = "fetch "+port;
                send(new Message(remoteip, remoteport, data));
            }
        }
        else if (cmd[0].equalsIgnoreCase("fetch"))
        {
            if (cmd.length != 3) System.out.println("Usage: fetch remoteip remoteport");
            else
            {
                String remoteip = getAbsoluteAddress(cmd[1]);
                Integer remoteport = parsePort(cmd[2]);
                if (remoteport == null){
                    System.out.println("Invalid port. Use a number from 1 to 65535.");
                    return;
                }
                String data = "fetch "+port;
                send(new Message(remoteip, remoteport, data));
            }
        }
        else if (cmd[0].equalsIgnoreCase("add"))
        {
            if (cmd.length != 3) System.out.println("Usage: add remoteip remoteport");
            else
            {
                Integer remoteport = parsePort(cmd[2]);
                if (remoteport == null){
                    System.out.println("Invalid port. Use a number from 1 to 65535.");
                    return;
                }
                addRemoteNode(cmd[1], remoteport);
            }
        }
        else if (cmd[0].equalsIgnoreCase("list"))
        {
            for(RemoteNode n: remotenodes)
            {
                System.out.println("Remote Node: "+n.address+":"+n.port);
            }
        }
        else if (cmd[0].equalsIgnoreCase("pingall"))
        {
            for(RemoteNode n: remotenodes)
            {
                send(new Message(n.address, n.port, "ping "+port));
            }
        }
        else if (cmd[0].equalsIgnoreCase("fetchall"))
        {
            for(RemoteNode n: remotenodes)
            {
                send(new Message(n.address, n.port, "fetch "+port));
            }
        }
        else if (cmd[0].equalsIgnoreCase("sendall"))
        {
            if (cmd.length < 2){
                System.out.println("Usage: sendall <message>");
            }
            else{
                String msg = msgArgsToString(cmd, 1);
                send(new Message(superpeer.address,superpeer.port,"broadcastall "+msg));
            }
        }else if (cmd[0].equalsIgnoreCase("join")){
            if (this.superpeer != null){
                System.out.println("You already have a superpeer! "+this.superpeer.address+":"+this.superpeer.port);
            }
            if (cmd.length != 3){System.out.println("Usage: join superip superport");}
            else{
                String r_ip = getAbsoluteAddress(cmd[1]);
                Integer r_port = parsePort(cmd[2]);
                if (r_port == null){
                    System.out.println("Invalid port. Use a number from 1 to 65535.");
                    return;
                }
                send(new Message(r_ip, r_port, "register "+port+" "+username));

            }
        }
        else if (cmd[0].equalsIgnoreCase("listnodes")) {
            if (this instanceof Superpeer superpeer1) {
                superpeer1.listNodes();
            }
        }else if (cmd[0].equalsIgnoreCase("countnodes")){
            if (cmd.length!=3){System.out.println("Usage: countnodes superip superport");}
            else{
                String remoteip = getAbsoluteAddress(cmd[1]);
                Integer remoteport = parsePort(cmd[2]);
                if (remoteport == null){
                    System.out.println("Invalid port. Use a number from 1 to 65535.");
                    return;
                }
                send(new Message(remoteip, remoteport, "countnodes "+port));
            }
        }else if (cmd[0].equalsIgnoreCase("viewchathistory")){
            if (cmd.length != 2){System.out.println("Usage: viewchathistory num_messages");}
            else{
                Integer numMessages = parseMessageCount(cmd[1]);
                if (numMessages == null){
                    System.out.println("Invalid message count. Use zero or a positive number.");
                    return;
                }
                List<Message> history = new ArrayList<>();
                for (Message msg : getMessageList()){
                    if (msg.getType() == MessageEnum.CHAT){
                        history.add(msg);
                    }
                }
                int firstMessage = Math.max(0, history.size() - numMessages);
                for (int i = history.size() - 1; i >= firstMessage; i--){
                    Message msg = history.get(i);
                    System.out.println(msg.getTime()+"|"+msg.getId()+"|"+msg.getSender().username+": "+msg.getData());
                }
            }
        }else if (cmd[0].equalsIgnoreCase("get")){
            if (cmd.length != 2){System.out.println("Usage: get message_id");}
            else{
                Message item = getMessage(cmd[1]);
                if (item!=null){
                    System.out.println(item);
                }else{
                    System.out.println("Invalid id. Check the list of messages using \"viewchathistory num_messages\"");
                }
            }
        }else if (cmd[0].equalsIgnoreCase("listknownsuperpeers")){
            if (knownSuperpeers.isEmpty()){
                System.out.println("No known superpeers");
            }
            for (RemoteNode sp:knownSuperpeers){
                System.out.println("Superpeer: " + sp.username + " at " + sp.address + ":" + sp.port);
            }
        }else if (cmd[0].equalsIgnoreCase("simulateloss")){
            if (cmd.length != 2){System.out.println("Usage: simulateloss loss_percentage");}
            else{
                percentagePacketsLost = Integer.parseInt(cmd[1]);
                System.out.println("Packet loss percentage = "+percentagePacketsLost);
            }
        }else if (cmd[0].equalsIgnoreCase("react")){
            if (cmd.length != 3) System.out.println("Usage: react messageID reaction");
            String messageID = cmd[1];
            String reaction = cmd[2];
            if (!reaction.equals("LIKE") && !reaction.equals("DISLIKE")){
                System.out.println("Reaction must be LIKE or DISLIKE");
                return;
            }
            String data = "reaction|"+messageID+"|"+username+"|"+reaction;
            send(new Message(superpeer.address,superpeer.port,
            "broadcastall "+data));
        }
        else
        {
            System.out.println("Unknown command");
        }
    }

    protected void printHelp()
    {
        System.out.println("Available commands:");
        System.out.println("  help                                      Show this command list");
        System.out.println("  hello                                     Print a greeting");
        System.out.println("  send <remoteip> <remoteport> <message>   Send a message to a node");
        System.out.println("  ping <remoteip> <remoteport>             Ping a node and fetch its neighbours");
        System.out.println("  fetch <remoteip> <remoteport>            Fetch a node's neighbours");
        System.out.println("  add <remoteip> <remoteport>              Add a remote node");
        System.out.println("  list                                      List known remote nodes");
        System.out.println("  pingall                                   Ping all known remote nodes");
        System.out.println("  fetchall                                  Fetch neighbours from all known remote nodes");
        System.out.println("  sendall <message>                        Broadcast a message to all nodes");
        System.out.println("  join <superip> <superport>               Join a superpeer");
        System.out.println("  listnodes                                 List registered nodes (superpeer only)");
        System.out.println("  countnodes <superip> <superport>         Request a superpeer's node count");
        System.out.println("  viewchathistory <num_messages>           Show recent chat messages");
        System.out.println("  get <message_id>                         Show a message by ID");
        System.out.println("  listknownsuperpeers                      List known superpeers");
        System.out.println("  simulateloss <percentage>                Set simulated packet loss (0-100)");
        System.out.println("  react <message_id> <LIKE|DISLIKE>        React to a message");
    }

    public void network(String remoteip, String line)
    {
        networkMessageAccepted = false;
        networkMessageTime = Instant.now();

        String messageID = null;

        if (line.startsWith("(")){
            int idEnd = line.indexOf(") ");
            if (idEnd > 1)
            {
                String[] metadata = line.substring(1, idEnd).split("\\|", 3);
                messageID = metadata[0];
                long receivedLogicalTime;
                if (metadata.length == 3) {
                    try {
                        networkMessageTime = Instant.ofEpochMilli(
                                Long.parseLong(metadata[1]));
                        receivedLogicalTime = Long.parseLong(metadata[2]);
                        networkMessageLogicalTime = receivedLogicalTime;
                        updateLogicalTime(receivedLogicalTime);
                    } catch (NumberFormatException e) {
                        System.out.println("Ignoring packet with invalid timestamp");
                        return;
                    }
                }
                line = line.substring(idEnd + 2);
            }
            
        }
        int separator = line.indexOf(": ");
        if (separator < 0)
        {
            System.out.println("Ignoring packet without a username from "+remoteip);
            return;
        }
        // Assign legacy packets an ID before forwarding so every hop can deduplicate them.
        if (messageID == null || messageID.isBlank())
        {
            messageID = UUID.randomUUID().toString();
        }
        String remoteUsername = line.substring(0, separator);
        String message = line.substring(separator + 2);
        boolean chatDelivery = message.equalsIgnoreCase("chat")
                || message.regionMatches(true, 0, "chat ", 0, 5);
        if (chatDelivery){
            message = message.length() == 4 ? "" : message.substring(5);
        }
        if (messageID != null && !seenMessageIDs.add(messageID))
        {
            System.out.println("Ignoring duplicate message "+messageID+" from "+remoteip);
            return;
        }
        networkMessageAccepted = true;
        Message received = new Message(address, port, message, remoteUsername, messageID,
                networkMessageTime, networkMessageLogicalTime);
        if (chatDelivery){
            received.setType(MessageEnum.CHAT);
        }
        received.sender.address = remoteip;
        received.sender.port = -1; 
        messageList.add(received);
        //if (received.type != MessageEnum.SYSTEM){System.out.println("N> "+remoteUsername+": "+message+" from "+remoteip);}
        System.out.println("N> "+formatMessage(received)+" from "+remoteip);
        networkMessageID = messageID;
        if (chatDelivery){
            return;
        }
        String[] parts = message.split(" ");
        if (parts[0].equalsIgnoreCase("ping"))
        {
            int remoteport = Integer.parseInt(parts[1]);
            send(new Message(remoteip, remoteport, "pong "+port));
            addRemoteNode(remoteip, remoteport);
        }
        if (parts[0].equalsIgnoreCase("heartbeat")){
            int remoteport = Integer.parseInt(parts[1]);
            sendToSuperpeer(new Message(remoteip,remoteport,"ping "+port));
        }
        else if (parts[0].equalsIgnoreCase("fetch"))
        {
            for(RemoteNode rn: remotenodes)
            {
                String data = "node "+rn.address+" "+rn.port;
                int remoteport = Integer.parseInt(parts[1]);
                send(new Message(remoteip, remoteport, data));
            }
        }
        else if (parts[0].equalsIgnoreCase("node"))
        {
            addRemoteNode(parts[1], Integer.parseInt(parts[2]));
        }
        else if (parts[0].equalsIgnoreCase("pong"))
        {
            int remoteport = Integer.parseInt(parts[1]);
            if (superpeer != null && superpeer.port == remoteport
                    && superpeer.address.equalsIgnoreCase(remoteip))
            {
                superpeerPongReceived = true;
                lastSuperpeerPong = 0;
            }
            addRemoteNode(remoteip, remoteport);
        }else if (parts[0].equalsIgnoreCase("countnodes")){
            System.out.println("Superpeer has "+parts[1]+" registered nodes");
        }else if (parts[0].equalsIgnoreCase("registerresponse")){
            if (parts.length != 3){return;}
            this.superpeer = new RemoteNode();
            this.superpeer.address = remoteip;
            this.superpeer.port = Integer.parseInt(parts[1]);
            this.superpeer.username = parts[2];
            addKnownSuperpeer(remoteip, this.superpeer.port, this.superpeer.username);
            send(new Message(remoteip, Integer.parseInt(parts[1]), "ping "+port, parts[2]));
        }else if (parts[0].equalsIgnoreCase("remove")){
            if (parts.length != 3) return;
            String removedIp = getAbsoluteAddress(parts[1]);
            Integer removedPort = parsePort(parts[2]);
            if (removedPort == null) return;
            for (java.util.Iterator<RemoteNode> it = remotenodes.iterator(); it.hasNext();){
                RemoteNode rn = it.next();
                if (rn.address.equalsIgnoreCase(removedIp) && rn.port == removedPort){
                    it.remove();
                }
            }
        }else if (parts[0].equalsIgnoreCase("nodehistoryresponse")){
            String history = message.substring("nodehistoryresponse ".length());
            String[] messages = history.split("\n");
            for (String msg:messages){
                String[] cmd = msg.split("\\|",5);
                if (cmd.length != 5){return;}
                String id = cmd[0];
                Instant time = Instant.parse(cmd[1]);
                String sender = cmd[2];
                String data = cmd[3];
                long lTime = Long.parseLong(cmd[4]);
                if (seenMessageIDs.add(id)){
                    Message historyMessage = new Message(address,port,data,sender,id,time,lTime);
                    historyMessage.setType(data.startsWith("reaction|")
                            ? MessageEnum.REACTION : MessageEnum.CHAT);
                    messageList.add(historyMessage);
                }
                updateLogicalTime(lTime);
            }
            System.out.println("Received chat history from superpeer");
        }else if (parts[0].equalsIgnoreCase("sendsuperpeersresponse")){
            String superpeerlist = message.substring("sendsuperpeersresponse ".length());
            if (superpeerlist.isBlank()) return;
            String[] superpeers = superpeerlist.split("\n");
            for (String sp:superpeers){
                String[] cmd = sp.split("\\|",3);
                if (cmd.length != 3){return;}
                addKnownSuperpeer(cmd[0], Integer.parseInt(cmd[1]), cmd[2]);
            }
        }else if (parts[0].equalsIgnoreCase("getnodesresponse")){
            String nodeslist = message.substring("getnodesresponse ".length());
            if (nodeslist.isBlank()) {return;}
            String[] nodes = nodeslist.split("\n");
            for (String n:nodes){
                String[] cmd = n.split("\\|",3);
                if (cmd.length != 3){return;}
                addRemoteNode(cmd[0], Integer.parseInt(cmd[1]),cmd[2]);
            }
        }else if (parts[0].equalsIgnoreCase("removesuperpeer")){
            if (parts.length != 3) return;
            String r_ip = parts[1];
            int r_port = parsePort(parts[2]);
            synchronized (knownSuperpeers) {
                for(java.util.Iterator<RemoteNode> it = knownSuperpeers.iterator(); it.hasNext();){
                    RemoteNode sp = it.next();
                    if (sp.address.equalsIgnoreCase(r_ip) && sp.port == r_port){
                        it.remove();
                    }
                }
            }
        }
    }
    public void addKnownSuperpeer(String ip, int superpeerPort, String superpeerUsername)
    {
        for (RemoteNode knownSuperpeer : knownSuperpeers){
            if (knownSuperpeer.port == superpeerPort
                    && knownSuperpeer.address.equalsIgnoreCase(ip)) return;
        }
        knownSuperpeers.add(new RemoteNode(ip, superpeerPort, superpeerUsername));
        System.out.println("Added superpeer " + superpeerUsername + " at " + ip + ":" + superpeerPort);
    }

    protected String networkMessageID;
    protected Instant networkMessageTime;
    protected boolean networkMessageAccepted;
    protected long networkMessageLogicalTime;
    public void sendToSuperpeer(Message message)
    {
        if (superpeer == null){
            System.out.println("Error: connect to a superpeer first");
            return;
        }
        String data = "receive " + message.recipient.address + " "
                + message.recipient.port + " " + message.data;
        send(new Message(superpeer.address, superpeer.port, data, username,
                message.id, message.time, message.logicalTime));
    }

    /** Broadcasts one GUI chat message through this node's superpeer network. */
    public void broadcastChat(Message message)
    {
        if (superpeer == null){
            System.out.println("Error: connect to a superpeer first");
            return;
        }
        message.setType(MessageEnum.CHAT);
        synchronized (messageList){
            messageList.add(message);
        }
        // Remember the local ID so the superpeer's fanout echo is not added again.
        seenMessageIDs.add(message.getId());
        Message envelope = new Message(superpeer.address, superpeer.port,
                "broadcastall " + message.getData(), username,
                message.getId(), message.getTime(), message.getLogicalTime());
        send(envelope);
    }

    // Serializes the message's stored sender and ID in the existing text protocol.
    public void send(Message msg)
    {
        if (msg == null || msg.id == null || msg.id.isBlank() || msg.id.length() > 128
                || msg.id.contains("|") || msg.id.matches(".*\\s+.*")
                || msg.time == null || msg.logicalTime < 0
                || msg.sender == null || msg.sender.username == null
                || msg.sender.username.isBlank() || msg.sender.username.matches(".*\\s+.*")
                || msg.recipient == null || msg.recipient.address == null
                || !msg.recipient.address.matches("[A-Za-z0-9._:%-]+")
                || msg.recipient.port < 1 || msg.recipient.port > 65535
                || msg.data == null || msg.data.isBlank())
        {
            System.out.println("Rejecting invalid outgoing message");
            return;
        }

        try
        {
            byte[] bytes = ("(" + msg.id + "|" + msg.time.toEpochMilli() + "|" + msg.logicalTime
                    + ") " + msg.sender.username + ": " + msg.data).getBytes();
            if (bytes.length > 65507)
            {
                System.out.println("Rejecting oversized outgoing message");
                return;
            }
            InetAddress inet = InetAddress.getByName(msg.recipient.address);
            try (DatagramSocket ds = new DatagramSocket()) {
                DatagramPacket packet = new DatagramPacket(bytes, bytes.length, inet, msg.recipient.port);
                if (ThreadLocalRandom.current().nextInt(100) < percentagePacketsLost){
                    return;
                }
                ds.send(packet);
                messageList.add(msg);
            }
        }
        catch(Exception e)
        {
            System.out.println("Could not send message: " + e.getMessage());
        }
    }

    //AI Assisted
    //returns a sorted version of local messageList
    //if Lamport timestamps are equal, UUIDs are tiebreakers
    public List<Message> getMessageList()
    {
        List<Message> sorted;
        synchronized (messageList){
            sorted = new ArrayList<>(messageList);
        }
        sorted.sort(
            (m1, m2) -> {
                int result = Long.compare(m1.getLogicalTime(), m2.getLogicalTime());

                if (result == 0) {
                    return m1.getId().compareTo(m2.getId());
                }
                return result;
            });
        return sorted;
    }

    public List<RemoteNode> getRemoteNodes()
    {
        return new ArrayList<>(remotenodes);
    }

    public void addRemoteNode(String ip, int p)
    {
        for(RemoteNode rn: remotenodes)
        {
            if (rn.address.equalsIgnoreCase(ip) && rn.port == p)
                return;
        }
        RemoteNode n = new RemoteNode();
        n.address = ip;
        n.port = p;
        remotenodes.add(n);
        send(new Message(ip, p, "ping "+port));
    }

    public void addRemoteNode(String ip, int p, String username)
    {
        for(RemoteNode rn: remotenodes)
        {
            if (rn.address.equalsIgnoreCase(ip) && rn.port == p)
                return;
        }
        RemoteNode n = new RemoteNode();
        n.address = ip;
        n.port = p;
        n.username = username;
        remotenodes.add(n);
        send(new Message(ip, p, "ping "+port));
    }
    public String msgArgsToString(String[] cmd, int index)
    {
        StringBuilder msg = new StringBuilder();
        for (int i = index; i < cmd.length; i++){
            if (i > index) msg.append(" ");
            msg.append(cmd[i]);
        }
        return msg.toString();
    }
    public Message getMessage(String id){
        for(Message msg:messageList){
            if (msg.id.equals(id)){return msg;}
        }
        return null;
    }

    public String formatMessage(Message message)
    {
        String data = message.getData();
        if (message.getType() == MessageEnum.REACTION){
            String[] reactionParts = data.split("\\|", 4);
            if (reactionParts.length == 4){
                return reactionParts[2] + " reacted " + reactionParts[3];
            }
        }
        return message.getSender().username + ": " + data;
    }
    public synchronized long nextLogicalTime()
    {
        return ++logicalTime;
    }
    public synchronized void updateLogicalTime(long netTime)
    {
        logicalTime = Math.max(logicalTime, netTime) + 1;
    }
    public boolean reconnectSuperpeer(){
        RemoteNode oldSuperpeer = this.superpeer;
        this.superpeer = null;
        for(RemoteNode sp:knownSuperpeers){
            try{
                if (sp.address.equalsIgnoreCase(oldSuperpeer.address)
            && sp.port==oldSuperpeer.port) {continue;}
            System.out.printf("Attempting to connect to %s at %s:%d\n",
                    sp.getUsername(), sp.getAddress(), sp.getPort());
            send(new Message(sp.address,sp.port,"register "+port+" "+username));
            try{
                Thread.sleep(15000);
            } catch (InterruptedException ex) {
                System.getLogger(Node.class.getName()).log(System.Logger.Level.ERROR, (String) null, ex);
                return false;
            }
            if (this.superpeer!=null){
                System.out.println("Connected to new superpeer");
                lastSuperpeerPong = 0;
                return true;
            }
            }catch (NullPointerException npe){
                System.out.println("No more superpeers to connect to. Please join a new superpeer manually");
                return false;
            }
        }
        System.out.println("Couldn't connect to a new superpeer");
        return false;
    }
}
