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
@SuppressWarnings({"CallToPrintStackTrace", "UseSpecificCatch"})
public class Node
{
    // Variables and containers
    public int port = 5000;
    public String address;
    public String username;
    public RemoteNode superpeer;
    public KeyboardListener klistener;
    public NetworkListener nlistener;
    public List<RemoteNode> remotenodes = new ArrayList<>();
    private final Set<String> seenMessageIDs = Collections.synchronizedSet(new HashSet<>());

    // Inner Classes
    public class RemoteNode
    {
        public String ipaddress;
        public int port;
        public String username;
    }

    public class Message{
        private final String id;
        private final Instant time;
        private final RemoteNode sender;
        private final RemoteNode recipient;
        private final String data;
        public Message(String remoteip, int remoteport, String data) {
            this(remoteip, remoteport, data, username, null);
        }

        public Message(String remoteip, int remoteport, String data, String senderUsername) {
            this(remoteip, remoteport, data, senderUsername, null);
        }

        public Message(String remoteip, int remoteport, String data, String senderUsername, String messageID) {
            this.id = messageID == null || messageID.isBlank()
                    ? UUID.randomUUID().toString() : messageID;
            this.time = Instant.now();

            this.sender = new RemoteNode();
            this.sender.ipaddress = address;
            this.sender.port = port;
            this.sender.username = senderUsername;

            this.recipient = new RemoteNode();
            this.recipient.ipaddress = remoteip;
            this.recipient.port = remoteport;

            this.data = data;
        }
    }

    public class KeyboardListener extends Thread
    {
        private Node node = null;
        public KeyboardListener(Node n)
        {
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
                    node.keyboard(line);
                }
            }catch (NoSuchElementException nsee){
                System.out.println("Node has been closed");
                try {
                    if (superpeer == null) return;
                    String ip;
                    try (DatagramSocket routeSocket = new DatagramSocket()) {
                        routeSocket.connect(InetAddress.getByName(superpeer.ipaddress), superpeer.port);
                        ip = routeSocket.getLocalAddress().getHostAddress();
                    }
                    sendToSuperpeer("remove "+ip+" "+port);
                } catch (Exception e) {
                    e.printStackTrace();
                }
            }
        }
    }

    public class NetworkListener extends Thread
    {
        private Node node = null;
        public NetworkListener(Node n)
        {
            node = n;
        }
        @Override
        public void run()
        {
            System.out.println("Starting network listener on port "+node.port);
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
                    System.out.println("Network packet RX from "+remoteip);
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

    public Node(String ip,int port,String username){
        this.address = ip;
        this.port = port;
        this.username = username;
    }

    // Main method
    public static void main(String[] args)
    {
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

    public void start()
    {
        System.out.println("Node starting on port "+port);
        klistener = new KeyboardListener(this);
        klistener.start();

        nlistener = new NetworkListener(this);
        nlistener.start();
    }

    public void keyboard(String line)
    {
        System.out.println("K> "+line);
        String[] cmd = line.split(" ");
        if (cmd[0].equalsIgnoreCase("hello"))
        {
            System.out.println("Hello back to you good sir!");
        }
        else if (cmd[0].equalsIgnoreCase("send"))
        {
            if (cmd.length < 4) System.out.println("Usage: send remoteip remoteport message");
            else
            {
                String remoteip = cmd[1];
                int remoteport = Integer.parseInt(cmd[2]);
                String data = msgArgsToString(cmd, 3);
                Message msg = new Message(remoteip,remoteport,data);
                sendToSuperpeer(msg);
            }
        }
        else if (cmd[0].equalsIgnoreCase("ping"))
        {
            if (cmd.length != 3) System.out.println("Usage: ping remoteip remoteport");
            else
            {
                String remoteip = cmd[1];
                int remoteport = Integer.parseInt(cmd[2]);
                String data = "ping "+port;
                send(remoteip, remoteport, data);

                data = "fetch "+port;
                send(remoteip, remoteport, data);
            }
        }
        else if (cmd[0].equalsIgnoreCase("fetch"))
        {
            if (cmd.length != 3) System.out.println("Usage: fetch remoteip remoteport");
            else
            {
                String remoteip = cmd[1];
                int remoteport = Integer.parseInt(cmd[2]);
                String data = "fetch "+port;
                send(remoteip, remoteport, data);
            }
        }
        else if (cmd[0].equalsIgnoreCase("add"))
        {
            if (cmd.length != 3) System.out.println("Usage: add remoteip remoteport");
            else
            {
                addRemoteNode(cmd[1], Integer.parseInt(cmd[2]));
            }
        }
        else if (cmd[0].equalsIgnoreCase("list"))
        {
            for(RemoteNode n: remotenodes)
            {
                System.out.println("Remote Node: "+n.ipaddress+":"+n.port);
            }
        }
        else if (cmd[0].equalsIgnoreCase("pingall"))
        {
            for(RemoteNode n: remotenodes)
            {
                send(n.ipaddress, n.port, "ping "+port);
            }
        }
        else if (cmd[0].equalsIgnoreCase("fetchall"))
        {
            for(RemoteNode n: remotenodes)
            {
                send(n.ipaddress, n.port, "fetch "+port);
            }
        }
        else if (cmd[0].equalsIgnoreCase("sendall"))
        {
            if (cmd.length < 2){
                System.out.println("Usage: sendall <message>");
            }
            else{
                String msg = msgArgsToString(cmd, 1);
                for (RemoteNode n : remotenodes){
                    send(n.ipaddress, n.port, msg);
                }
            }
        }else if (cmd[0].equalsIgnoreCase("join")){
            if (this.superpeer != null){
                System.out.println("You already have a superpeer! "+this.superpeer.ipaddress+":"+this.superpeer.port);
            }
            if (cmd.length != 3){System.out.println("Usage: join superip superport");}
            else{
                String r_ip = cmd[1];
                int r_port = Integer.parseInt(cmd[2]);
                send(r_ip,r_port,"register "+port+" "+username);

            }
        }
        else if (cmd[0].equalsIgnoreCase("listnodes")) {
            if (this instanceof Superpeer superpeer1) {
                superpeer1.listNodes();
            }
        }else if (cmd[0].equalsIgnoreCase("countnodes")){
            if (cmd.length!=3){System.out.println("Usage: countnodes superip superport");}
            else{
                String remoteip = cmd[1];
                int remoteport = Integer.parseInt(cmd[2]);
                send(remoteip,remoteport,"countnodes "+port);
            }
        }
        else
        {
            System.out.println("Unknown command");
        }
    }

    public void network(String remoteip, String line)
    {
        duplicateMessage = false;
        // Keep the message identifier separate from the username and payload so
        // forwarded packets can be sent with the original identifier intact.
        String messageID = null;
        if (line.startsWith("("))
        {
            int idEnd = line.indexOf(") ");
            if (idEnd > 1)
            {
                messageID = line.substring(1, idEnd);
                line = line.substring(idEnd + 2);
            }
        }
        int separator = line.indexOf(": ");
        if (separator < 0)
        {
            System.out.println("Ignoring packet without a username from "+remoteip);
            return;
        }
        String remoteUsername = line.substring(0, separator);
        String message = line.substring(separator + 2);
        if (messageID != null && !seenMessageIDs.add(messageID))
        {
            duplicateMessage = true;
            System.out.println("Ignoring duplicate message "+messageID+" from "+remoteip);
            return;
        }
        System.out.println("N> "+remoteUsername+": "+message+" from "+remoteip);
        networkMessageID = messageID;
        String[] parts = message.split(" ");
        if (parts[0].equalsIgnoreCase("ping"))
        {
            int remoteport = Integer.parseInt(parts[1]);
            send(remoteip, remoteport, "pong "+port);
            addRemoteNode(remoteip, remoteport);
        }
        else if (parts[0].equalsIgnoreCase("fetch"))
        {
            for(RemoteNode rn: remotenodes)
            {
                String data = "node "+rn.ipaddress+" "+rn.port;
                int remoteport = Integer.parseInt(parts[1]);
                send(remoteip, remoteport, data);
            }
        }
        else if (parts[0].equalsIgnoreCase("node"))
        {
            addRemoteNode(parts[1], Integer.parseInt(parts[2]));
        }
        else if (parts[0].equalsIgnoreCase("pong"))
        {
            addRemoteNode(remoteip, Integer.parseInt(parts[1]));
        }else if (parts[0].equalsIgnoreCase("countnodes")){
            System.out.println("Superpeer has "+parts[1]+" registered nodes");
        }else if (parts[0].equalsIgnoreCase("registerresponse")){
            if (parts.length != 3){return;}
            this.superpeer = new RemoteNode();
            this.superpeer.ipaddress = remoteip;
            this.superpeer.port = Integer.parseInt(parts[1]);
            this.superpeer.username = parts[2];
            send(remoteip,Integer.parseInt(parts[1]),"ping "+port,parts[2]);
        }else if (parts[0].equalsIgnoreCase("remove")){
            // A removal notification is informational for ordinary nodes.
        }
    }

    protected String networkMessageID;
    protected boolean duplicateMessage;

    public void send(String remoteip, int remoteport, String data)
    {
        send(new Message(remoteip,remoteport,data));
    }

    public void send(String remoteip, int remoteport, String data, String senderUsername)
    {
        send(new Message(remoteip, remoteport, data, senderUsername));
    }

    public void send(String remoteip, int remoteport, String data, String senderUsername, String messageID)
    {
        send(new Message(remoteip, remoteport, data, senderUsername, messageID));
    }

    public void sendToSuperpeer(String data, String messageID){
        try{
            send(superpeer.ipaddress, superpeer.port, data, username, messageID);
        }catch(NullPointerException npe){
            System.out.println("Error: connect to a superpeer first");
        }
    }

    public void sendToSuperpeer(Message message){
        String route = "receive " + message.recipient.ipaddress + " "
                + message.recipient.port + " " + message.data;
        sendToSuperpeer(route, message.id.toString());
    }

    // Serializes the message's stored sender and ID in the existing text protocol.
    public void send(Message msg)
    {
        try
        {
            byte[] bytes = ("(" +msg.id + ") " +msg.sender.username+": "+msg.data).getBytes();
            InetAddress inet = InetAddress.getByName(msg.recipient.ipaddress);
            try (DatagramSocket ds = new DatagramSocket()) {
                DatagramPacket packet = new DatagramPacket(bytes, bytes.length, inet, msg.recipient.port);
                ds.send(packet);
            }
        }
        catch(Exception e)
        {
            e.printStackTrace();
        }
    }
    public void sendToSuperpeer(String data){
        try{
            send(superpeer.ipaddress,superpeer.port,data);
        }catch(NullPointerException npe){
            System.out.println("Error: connect to a superpeer first");
        }
    }

    public void addRemoteNode(String ip, int p)
    {
        for(RemoteNode rn: remotenodes)
        {
            if (rn.ipaddress.equalsIgnoreCase(ip) && rn.port == p)
                return;
        }
        RemoteNode n = new RemoteNode();
        n.ipaddress = ip;
        n.port = p;
        remotenodes.add(n);

        send(ip, p, "ping "+port);
    }
    public String msgArgsToString(String[] cmd, int index){
        StringBuilder msg = new StringBuilder();
        for (int i = index; i<cmd.length;i++){
            if (i>index) msg.append(" ");
            msg.append(cmd[i]);
        }
        return msg.toString();
    }
}
