import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;
@SuppressWarnings({"CallToPrintStackTrace", "UseSpecificCatch","UnnecessaryReturnStatement"})
public class Superpeer extends Node{
    private List<RemoteNode> nodes = new ArrayList<RemoteNode>();
    private List<RemoteNode> superpeers = new ArrayList<RemoteNode>();
    private List<Message> messageList = new ArrayList<Message>();
    public Superpeer(String ip,int port,String username){
        super(ip,port,username);
        this.superpeer = new RemoteNode();
        this.superpeer.ipaddress = ip;
        this.superpeer.port = port;
        this.superpeer.username = username;
    }
    public void addNode(String ip, int port, String username){
        for (RemoteNode rn:nodes){
            if (rn.ipaddress.equalsIgnoreCase(ip) && rn.port == port){
                return;
            }
        }
        RemoteNode node = new RemoteNode();
        node.ipaddress = ip;
        node.port = port;
        node.username = username;
        nodes.add(node);
        System.out.println("Registered node "+username+" on "+ip+":"+port);
    }
    @Override
    public void network(String remoteip, String line){
        super.network(remoteip, line);
        if (duplicateMessage) return;
        // Strip the message ID before parsing the sender name and command.
        if (line.startsWith("(")) {
            int idEnd = line.indexOf(") ");
            if (idEnd > 1) line = line.substring(idEnd + 2);
        }
        int separator = line.indexOf(": ");
        if (separator < 0)
        {
            System.out.println("Ignoring packet without a username from "+remoteip);
            return;
        }
        String message = line.substring(separator + 2);
        String originalSender = line.substring(0, separator);
        String[] cmd = message.split(" ");
        /*Tells the superpeer when an ordinary node wishes to join*/
        if (cmd[0].equalsIgnoreCase("register")){
            if (cmd.length != 3) return;
            else{
                try{
                    int r_port = Integer.parseInt(cmd[1]);
                    String r_username = cmd[2];
                    addNode(remoteip, r_port,r_username);
                    send(new Message(remoteip, r_port, "registerresponse "+port+" "+username));
                }catch(Exception e){
                    e.printStackTrace();
                }
            }
        }else if (cmd[0].equalsIgnoreCase("countnodes")){
            if (cmd.length != 2){return;}
            int count = nodes.size();
            int r_port = Integer.parseInt(cmd[1]);
            send(new Message(remoteip, r_port, "countnodes "+count));
        }else if (cmd[0].equalsIgnoreCase("connectsuperpeer")){
            if (cmd.length != 4){return;}
            else{
                RemoteNode rn = new RemoteNode();
                rn.ipaddress = cmd[1];
                rn.port = Integer.parseInt(cmd[2]);
                rn.username = cmd[3];
                superpeers.add(rn);
                System.out.println("Registered superpeer "+rn.username+", "+rn.ipaddress+":"+rn.port);
                send(new Message(rn.ipaddress, rn.port,
                        "connectsuperpeerresponse "+address+" "+port+" "+username));
            }
        }else if (cmd[0].equalsIgnoreCase("connectsuperpeerresponse")){
            if (cmd.length != 4) return;
            RemoteNode rn = new RemoteNode();
            rn.ipaddress = cmd[1];
            rn.port = Integer.parseInt(cmd[2]);
            rn.username = cmd[3];
            superpeers.add(rn);
            System.out.println("Connected to superpeer "+rn.username+", "+rn.ipaddress+":"+rn.port);
        }else if (cmd[0].equalsIgnoreCase("receive")){
            // super.ip, super.port, receive targetip targetport msg, super.username
            if (cmd.length <4) return;
            else{
                String r_ip = cmd[1];
                int r_port = Integer.parseInt(cmd[2]);
                String msg = msgArgsToString(cmd,3);
                if (r_ip.equals(this.address) && r_port == this.port){
                    System.out.println(msg);
                }
                for(RemoteNode node:nodes){
                    if (node.ipaddress.equalsIgnoreCase(r_ip) && node.port == r_port){
                        send(new Message(node.ipaddress, node.port, msg, originalSender, networkMessageID));
                    }
                }
                for(RemoteNode sp:superpeers){
                    send(new Message(sp.ipaddress, sp.port,
                            "broadcast "+r_ip+" "+r_port+" "+msg, sp.username, networkMessageID));
                }
            }
        }else if (cmd[0].equalsIgnoreCase("broadcast")){
            if (cmd.length < 4) return;
            String r_ip = cmd[1];
            int r_port = Integer.parseInt(cmd[2]);
            String msg = msgArgsToString(cmd, 3);
            if (r_ip.equals(this.address) && r_port == this.port){
                System.out.println(msg);
            }
            for(RemoteNode node:nodes){
                if (node.ipaddress.equalsIgnoreCase(r_ip) && node.port == r_port){
                    send(new Message(node.ipaddress, node.port, msg, originalSender, networkMessageID));
                }
            }
            for (RemoteNode sp:superpeers){
                send(new Message(sp.ipaddress, sp.port,
                        "broadcast "+r_ip+" "+r_port+" "+msg, username, networkMessageID));
            }
        }else if (cmd[0].equalsIgnoreCase("remove")){
            if (cmd.length != 3) return;
            String r_ip = cmd[1];
            int r_port;
            try {
                r_port = Integer.parseInt(cmd[2]);
            } catch (NumberFormatException malformed) {
                return;
            }
            for (java.util.Iterator<RemoteNode> it = nodes.iterator(); it.hasNext();){
                RemoteNode n = it.next();
                if (n.ipaddress.equalsIgnoreCase(r_ip) && n.port == r_port){
                    it.remove();
                    System.out.println("Removed node "+n.username+" at "+n.ipaddress+":"+r_port);
                }
            }
            for (java.util.Iterator<RemoteNode> it = remotenodes.iterator(); it.hasNext();){
                RemoteNode n = it.next();
                if (n.ipaddress.equalsIgnoreCase(r_ip) && n.port == r_port){
                    it.remove();
                }
            }
            for (RemoteNode sp:superpeers){
                send(new Message(sp.ipaddress, sp.port,
                        "remove "+r_ip+" "+r_port, sp.username, networkMessageID));
            }
        }
    }
    @Override
    public void keyboard(String line){
        super.keyboard(line);
        String[] parts = line.split(" ");
        if (parts[0].equalsIgnoreCase("connectsuperpeer")){
            if (parts.length != 3){System.out.println("Usage: connectsuperpeer superpeerip supperpeerport");}
            else{
                String r_ip = parts[1];
                int r_port = Integer.parseInt(parts[2]);
                send(new Message(r_ip, r_port, "connectsuperpeer "+address+" "+port+" "+username));
            }
        }
    }
    public void listNodes(){
        for(RemoteNode rn:nodes){
            System.out.println("Node: "+rn.ipaddress+":"+rn.port);
        }
    }
    public static void main(String args[]){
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
